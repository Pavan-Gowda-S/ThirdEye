package ai.secondsense.app.dashboard

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.Inet4Address
import android.text.format.Formatter
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import java.net.NetworkInterface
import java.util.Collections

/**
 * Ticket #30 — a tiny embedded HTTP server so a laptop on the SAME local network (the
 * phone's own Wi-Fi/hotspot — no internet involved anywhere, required for the airplane-mode
 * demo, #31) can watch a live dashboard mirroring the on-device HUD. MainActivity calls
 * [publish] once per frame with a JSON snapshot; every browser polling [/state.json] gets it.
 *
 * Deliberately just telemetry, not a video stream — the real UI is audio+haptics for the
 * user (Bible), this is a SPECTATOR view for judges/demo-partners, kept lightweight.
 */
class DashboardServer(port: Int = 8085) : NanoHTTPD(port) {

    @Volatile private var stateJson: String = "{}"
    @Volatile private var frameJpeg: ByteArray? = null

    /** Call once per frame with a JSON string describing the current pipeline state. */
    fun publish(json: String) {
        stateJson = json
    }

    /**
     * Latest camera frame as JPEG bytes, for the laptop-side 3D room demo (laptop/room3d/).
     * Optional, debug-only: a spectator on the same Wi-Fi can GET /frame.jpg. No effect on the
     * on-device pipeline beyond one JPEG encode on a throttled subset of frames.
     */
    fun publishFrame(jpeg: ByteArray) {
        synchronized(frameLock) {
            frameJpeg = jpeg
            frameSeq++
            frameLock.notifyAll()
        }
    }

    private val frameLock = Object()
    @Volatile private var frameSeq = 0L

    /**
     * Endless multipart JPEG stream (MJPEG) for the live camera panel at /stream.mjpg. Each
     * newly published frame is pushed as soon as it arrives; if no new frame comes for a second,
     * the last one is re-sent so the connection stays open.
     */
    private inner class MjpegStream : java.io.InputStream() {
        private var seen = -1L
        private var buf = ByteArray(0)
        private var pos = 0

        private fun nextChunk(): Boolean {
            val jpeg: ByteArray
            synchronized(frameLock) {
                val deadline = System.currentTimeMillis() + 1000L
                while (frameJpeg == null || frameSeq == seen) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L && frameJpeg != null) break
                    frameLock.wait(maxOf(left, 50L))
                }
                jpeg = frameJpeg ?: return false
                seen = frameSeq
            }
            val head = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpeg.size}\r\n\r\n".toByteArray()
            buf = head + jpeg + "\r\n".toByteArray()
            pos = 0
            return true
        }

        override fun read(): Int {
            if (pos >= buf.size && !nextChunk()) return -1
            return buf[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= buf.size && !nextChunk()) return -1
            val n = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, n)
            pos += n
            return n
        }
    }

    /**
     * [start] but tolerant of the port still being held by a just-killed previous instance of
     * the app (the socket can linger for a second or two after force-stop). Retries a few times
     * before giving up. Returns true if the server is listening. Call OFF the main thread.
     */
    fun startWithRetry(attempts: Int = 6, delayMs: Long = 400L): Boolean {
        repeat(attempts) { i ->
            try {
                start(SOCKET_READ_TIMEOUT, false)
                Log.i(TAG, "listening on :$listeningPort (attempt ${i + 1})")
                return true
            } catch (e: java.io.IOException) {
                Log.w(TAG, "bind attempt ${i + 1}/$attempts failed: ${e.message}")
                try {
                    Thread.sleep(delayMs)
                } catch (_: InterruptedException) {
                    return false
                }
            }
        }
        return false
    }

    override fun serve(session: IHTTPSession): Response {
        return when (session.uri) {
            "/state.json" -> newFixedLengthResponse(Response.Status.OK, "application/json", stateJson)
            "/stream.mjpg" -> newChunkedResponse(
                Response.Status.OK, "multipart/x-mixed-replace; boundary=frame", MjpegStream(),
            )
            "/frame.jpg" -> {
                val f = frameJpeg
                if (f == null) newFixedLengthResponse(Response.Status.NO_CONTENT, "text/plain", "")
                else newFixedLengthResponse(Response.Status.OK, "image/jpeg", f.inputStream(), f.size.toLong())
            }
            else -> newFixedLengthResponse(Response.Status.OK, "text/html", DASHBOARD_HTML)
        }
    }

    companion object {
        private const val TAG = "SecondSense/dashboard"

        /** Picks the Wi-Fi interface's address (names starting "wlan") first, else the first candidate. */
        internal fun preferWifi(candidates: List<Pair<String, String?>>): String? {
            val usable = candidates.filter { it.second != null }
            return usable.firstOrNull { it.first.startsWith("wlan") }?.second ?: usable.firstOrNull()?.second
        }

        /** The active Wi-Fi network's IPv4 address, or null when the phone is not on Wi-Fi. */
        private fun wifiIpv4(context: Context?): String? {
            if (context == null) return null
            return try {
                val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                val net = cm?.activeNetwork ?: return null
                val caps = cm.getNetworkCapabilities(net) ?: return null
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
                cm.getLinkProperties(net)?.linkAddresses
                    ?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
            } catch (t: Throwable) {
                Log.w(TAG, "Wi-Fi address lookup failed: ${t.message}")
                null
            }
        }

        /**
         * First non-loopback IPv4 address. Primary path is NetworkInterface (works whether
         * the phone is a Wi-Fi CLIENT or acting as its own hotspot — the realistic
         * airplane-mode demo setup, #31 — unlike WifiManager, which only reports the address
         * in client mode). Some ROMs restrict interface visibility for regular apps though
         * (observed on this MIUI test phone: NetworkInterface enumeration silently returned
         * nothing despite `adb shell ip addr` showing a real address), so [context] enables a
         * WifiManager fallback for client-mode Wi-Fi specifically.
         */
        fun localIpAddress(context: Context? = null): String? {
            // 1) The Wi-Fi network's own address: what a laptop on the same Wi-Fi must connect to.
            wifiIpv4(context)?.let {
                Log.i(TAG, "Wi-Fi address: $it")
                return it
            }
            // 2) Any interface. Wi-Fi-looking names come first, so a USB-tether address is only a last resort.
            val fromInterfaces = try {
                val candidates = Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { ni ->
                    Collections.list(ni.inetAddresses)
                        .filterIsInstance<Inet4Address>()
                        .filterNot { it.isLoopbackAddress }
                        .map { ni.name to it.hostAddress }
                }
                preferWifi(candidates)
            } catch (t: Throwable) {
                Log.w(TAG, "NetworkInterface lookup failed: ${t.message}")
                null
            }
            if (fromInterfaces != null) {
                Log.i(TAG, "localIpAddress via NetworkInterface: $fromInterfaces")
                return fromInterfaces
            }
            if (context == null) {
                Log.w(TAG, "localIpAddress: NetworkInterface found nothing, no context for WifiManager fallback")
                return null
            }
            return try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val ipInt = wm?.connectionInfo?.ipAddress ?: 0
                val addr = if (ipInt != 0) Formatter.formatIpAddress(ipInt) else null
                Log.i(TAG, "localIpAddress via WifiManager fallback: $addr")
                addr
            } catch (t: Throwable) {
                Log.w(TAG, "WifiManager fallback failed: ${t.message}")
                null
            }
        }

        /**
         * Admin / judge dashboard. One self-contained page: live camera with detection boxes,
         * the pipeline drawn as six stages with live values, a "why" panel, performance
         * sparkline, an event timeline, and plain-English explainers. No external assets, so it
         * works offline. Data comes from /state.json (published by MainActivity once per frame)
         * and /frame.jpg.
         */
        private val DASHBOARD_HTML = """
            <!doctype html><html><head><meta charset="utf-8">
            <title>SecondSense — Backend Dashboard</title>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              :root { --bg:#0b0f14; --card:#141a22; --line:#232c38; --mut:#8b98a5; --txt:#e6edf3;
                      --blue:#3b82f6; --red:#ef4444; --amber:#f59e0b; --green:#22c55e; }
              * { box-sizing:border-box; }
              body { margin:0; padding:20px; background:var(--bg); color:var(--txt);
                     font-family:-apple-system, Segoe UI, Roboto, sans-serif; }
              header { display:flex; align-items:center; gap:12px; flex-wrap:wrap; }
              h1 { font-size:22px; margin:0; }
              h2 { font-size:13px; text-transform:uppercase; letter-spacing:.08em; color:var(--mut);
                   margin:26px 0 10px; font-weight:600; }
              .pill { font-size:12px; padding:4px 10px; border-radius:999px; background:#1f2937; color:var(--mut); }
              .pill.live { background:#052e1a; color:var(--green); }
              .pill.off { background:#3b0d0d; color:var(--red); }
              .sub { color:var(--mut); font-size:14px; line-height:1.55; max-width:960px; margin:8px 0 0; }
              .grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(300px,1fr)); gap:14px; }
              .card { background:var(--card); border:1px solid var(--line); border-radius:14px; padding:16px; }
              .label { font-size:11px; text-transform:uppercase; letter-spacing:.07em; color:var(--mut); margin-bottom:8px; }
              .big { font-size:19px; font-weight:650; line-height:1.4; }
              #camwrap { position:relative; width:100%; aspect-ratio:4/3; background:#000; border-radius:10px; overflow:hidden; }
              #cam { width:100%; height:100%; object-fit:contain; display:block; }
              #overlay { position:absolute; inset:0; width:100%; height:100%; pointer-events:none; }
              #camnone { position:absolute; inset:0; display:none; align-items:center; justify-content:center;
                         color:var(--mut); font-size:14px; text-align:center; padding:20px; }
              .why { font-size:15px; line-height:1.6; }
              .why li { margin:7px 0; }
              .pipe { display:grid; grid-template-columns:repeat(auto-fit,minmax(170px,1fr)); gap:10px; }
              .stage { background:#0f141b; border:1px solid var(--line); border-radius:12px; padding:13px;
                       transition:border-color .25s, box-shadow .25s; }
              .stage.pulse { border-color:var(--blue); box-shadow:0 0 0 3px #3b82f640; }
              .stage .n { font-size:11px; color:var(--mut); }
              .stage .t { font-weight:650; margin:3px 0 6px; font-size:15px; }
              .stage .d { font-size:12px; color:var(--mut); line-height:1.45; min-height:52px; }
              .stage .v { margin-top:10px; font-size:13px; line-height:1.4; word-break:break-word; color:#cbd5e1; }
              .stat { display:flex; justify-content:space-between; gap:10px; padding:7px 0; border-bottom:1px solid var(--line); font-size:14px; }
              .stat:last-child { border-bottom:none; }
              .stat span:last-child { color:var(--txt); font-weight:600; text-align:right; }
              #spark { width:100%; height:90px; display:block; }
              .ev { display:flex; gap:10px; align-items:flex-start; padding:8px 0; border-bottom:1px solid var(--line); font-size:14px; }
              .ev:last-child { border-bottom:none; }
              .ev .txt { flex:1; line-height:1.4; }
              .chip { font-size:11px; padding:2px 8px; border-radius:6px; white-space:nowrap; text-transform:uppercase; letter-spacing:.04em; }
              .k-speech { background:#0c2a4a; color:#7db8ff; }
              .k-alarm { background:#3b0d0d; color:#fca5a5; }
              .k-hazard { background:#3a2a06; color:#fcd34d; }
              .k-mode { background:#0d2e1d; color:#86efac; }
              .ago { color:var(--mut); font-size:12px; white-space:nowrap; }
              details { border-top:1px solid var(--line); padding:10px 0; }
              details:first-of-type { border-top:none; }
              summary { cursor:pointer; font-weight:600; font-size:15px; }
              details p { color:#b4bfcb; font-size:14px; line-height:1.6; margin:8px 0 0; }
              button { background:#1d4ed8; color:#fff; border:none; border-radius:9px; padding:9px 14px; font-size:14px; cursor:pointer; }
              button:hover { background:#2563eb; }
              #tourline { margin-top:12px; font-size:15px; color:#cbd5e1; min-height:44px; line-height:1.5; }
            </style></head>
            <body>
              <header>
                <h1>SecondSense — Backend Dashboard</h1>
                <span class="pill" id="conn">connecting…</span>
                <span class="pill" id="mode">—</span>
                <span class="pill" id="uptime">—</span>
              </header>
              <div class="sub">
                Live view of the phone's on-device pipeline. Every frame goes through the stages below,
                left to right, and the decision comes out as speech, beeps and vibration. Nothing is sent
                to the internet: the phone does the work itself.
              </div>

              <h2>1 · Live camera and the decision it drives</h2>
              <div class="grid">
                <div class="card">
                  <div class="label">What the camera sees (boxes = detected objects)</div>
                  <div id="camwrap">
                    <img id="cam" alt="live camera" src="/stream.mjpg">
                    <canvas id="overlay"></canvas>
                    <div id="camnone">No camera image yet. Start the app and point the camera ahead.</div>
                  </div>
                </div>
                <div class="card">
                  <div class="label">Why the app is saying this right now</div>
                  <ul class="why" id="why"><li>Waiting for the phone…</li></ul>
                </div>
              </div>

              <h2>2 · The pipeline, one frame from left to right</h2>
              <div class="pipe">
                <div class="stage" id="st1"><div class="n">STAGE 1</div><div class="t">Camera</div>
                  <div class="d">Each camera frame enters the pipeline. Frames the phone cannot use are skipped.</div>
                  <div class="v" id="st1v">—</div></div>
                <div class="stage" id="st2"><div class="n">STAGE 2</div><div class="t">Object detector (YOLO)</div>
                  <div class="d">Finds and names objects in the frame, such as people, chairs, bags, and stairs.</div>
                  <div class="v" id="st2v">—</div></div>
                <div class="stage" id="st3"><div class="n">STAGE 3</div><div class="t">Depth (Depth-Anything V2)</div>
                  <div class="d">Estimates how far each part of the scene is, so the app knows what is close.</div>
                  <div class="v" id="st3v">—</div></div>
                <div class="stage" id="st4"><div class="n">STAGE 4</div><div class="t">Hazard check</div>
                  <div class="d">Looks for a drop-off, a blocked path, or a camera that cannot see the ground.</div>
                  <div class="v" id="st4v">—</div></div>
                <div class="stage" id="st5"><div class="n">STAGE 5</div><div class="t">Decision</div>
                  <div class="d">Picks the one most important thing to report, by distance and direction.</div>
                  <div class="v" id="st5v">—</div></div>
                <div class="stage" id="st6"><div class="n">STAGE 6</div><div class="t">Output</div>
                  <div class="d">Speech, beeps and vibration. The phone speaks and buzzes; nothing leaves the phone.</div>
                  <div class="v" id="st6v">—</div></div>
              </div>
              <div style="margin-top:12px;"><button id="tourbtn" onclick="tour()">Play pipeline tour</button></div>
              <div id="tourline"></div>

              <h2>3 · Performance and health</h2>
              <div class="grid">
                <div class="card">
                  <div class="label">Detection time per frame (ms) — last 120 frames. Dashed line = 400 ms.</div>
                  <canvas id="spark"></canvas>
                  <div style="margin-top:10px;" class="stat"><span>Frames per second</span><span id="fps">—</span></div>
                  <div class="stat"><span>Slowest-10% frame time (p90)</span><span id="p90">—</span></div>
                </div>
                <div class="card">
                  <div class="stat"><span>Heat level</span><span id="thermal">—</span></div>
                  <div class="stat"><span>Power policy in use</span><span id="policy">—</span></div>
                  <div class="stat"><span>Battery temperature</span><span id="batt">—</span></div>
                  <div class="stat"><span>Thermal headroom (1.0 = fine)</span><span id="headroom">—</span></div>
                  <div class="stat"><span>Steps counted</span><span id="steps">—</span></div>
                  <div class="stat"><span>Objects remembered</span><span id="memory">—</span></div>
                  <div class="stat"><span>Spoken cues</span><span id="sonify">—</span></div>
                </div>
              </div>

              <h2>4 · Event timeline (newest first)</h2>
              <div class="card" id="events"><div class="ev"><span class="txt">Waiting for events…</span></div></div>

              <h2>5 · How it works, in plain English</h2>
              <div class="grid">
                <div class="card">
                  <details open><summary>Everything runs on the phone</summary>
                    <p>The detector, the depth model, the hazard check and the speech all run on the phone.
                    This page only reads a snapshot the phone publishes on the local network. It works with
                    airplane mode on, and no camera image is stored anywhere.</p></details>
                  <details><summary>Object detector (YOLO)</summary>
                    <p>A small neural network looks at each frame and draws a box around known objects with a
                    confidence score. Boxes above the confidence threshold are kept, then overlapping duplicates
                    are merged.</p></details>
                  <details><summary>Depth (Depth-Anything V2)</summary>
                    <p>A second network estimates how far each pixel is from the camera. Each object's box is
                    checked against this depth map to get a closeness value, shown as "prox" on the boxes:
                    the closer, the higher and the redder.</p></details>
                </div>
                <div class="card">
                  <details><summary>Hazard check</summary>
                    <p>Looks at the lower part of the scene for a sudden step down (a drop-off) and watches whether
                    the ground can be seen. A step down is confirmed with the phone's barometer, which senses
                    height change, before the strongest warning is used.</p></details>
                  <details><summary>Decision</summary>
                    <p>Many objects can be in view, so the app reports only the one most important for the walk:
                    the closest one in the path. Things that stay still and are already known are reported less
                    often, so the app does not repeat itself.</p></details>
                  <details><summary>Output</summary>
                    <p>Speech says what is ahead. Beeps (loud) mark something very close or a blocked path in
                    walking mode. Vibration marks the same moments silently. The timeline on this page records
                    each of them.</p></details>
                </div>
                <div class="card">
                  <details><summary>Heat protection</summary>
                    <p>If the phone gets hot, the app processes fewer frames and skips the heaviest work, so it
                    keeps warnings going rather than crashing. The heat level above shows which step is active.</p></details>
                  <details><summary>Modes</summary>
                    <p>Walking mode speaks on its own and beeps for close objects. Standing or sitting modes speak
                    less and do not beep. The mode is picked by voice, menu, or from movement sensors.</p></details>
                </div>
              </div>

              <script>
                const SPARK_N = 120;
                const TOUR = [
                  'Stage 1: the camera gives the app one frame at a time.',
                  'Stage 2: the object detector names and boxes the objects it sees.',
                  'Stage 3: the depth model says how far each object is.',
                  'Stage 4: the hazard check looks for drop-offs and blocked paths.',
                  'Stage 5: the decision picks the one most important thing to report.',
                  'Stage 6: that decision becomes speech, a beep, or a buzz on the phone.'
                ];
                let lastFrames = null, lastT = 0, fpsVal = 0, inferHist = [], tourTimer = null, tourIdx = 0;

                const $ = id => document.getElementById(id);
                const esc = s => String(s == null ? '' : s).replace(/[&<>"']/g, c =>
                  ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[c]);
                const fmtDur = s => (s >= 3600 ? Math.floor(s/3600) + 'h ' : '') +
                  (s >= 60 ? Math.floor((s % 3600)/60) + 'm ' : '') + (s % 60) + 's';
                const fmtAgo = s => s < 60 ? s + 's ago' : Math.floor(s/60) + 'm ago';
                const trunc = (t, n) => (t && t.length > n) ? t.slice(0, n - 1) + '…' : (t || '');

                const HAZ = {
                  SAFE: 'Clear', DROP_CONFIRMED: 'Drop-off ahead (confirmed)', POSSIBLE_DROP: 'Possible step down',
                  SCENE_NOT_TRAVERSABLE: 'Path blocked', SENSOR_BLOCKED: 'Camera cannot see the ground'
                };

                function pulseStages() {
                  document.querySelectorAll('.stage').forEach(e => {
                    e.classList.add('pulse');
                    setTimeout(() => e.classList.remove('pulse'), 220);
                  });
                }

                function nearestOf(dets) {
                  if (!dets.length) return null;
                  return dets.reduce((a, b) => (parseFloat(b.prox) > parseFloat(a.prox) ? b : a));
                }

                function render(s) {
                  if (s.frames == null) return; // phone has not published a frame yet
                  const now = performance.now();
                  if (s.frames !== lastFrames) {
                    if (lastFrames !== null) {
                      const dt = (now - lastT) / 1000;
                      if (dt > 0) fpsVal = (s.frames - lastFrames) / dt;
                    }
                    inferHist.push(s.inferMs || 0);
                    if (inferHist.length > SPARK_N) inferHist.shift();
                    lastFrames = s.frames; lastT = now;
                    pulseStages();
                  }
                  const dets = s.detections || [];
                  const near = nearestOf(dets);
                  const cueSide = s.cueDir === 'L' ? 'on your left' : s.cueDir === 'R' ? 'on your right' : 'straight ahead';
                  const cueP = parseFloat(s.cueProx) || 0;
                  const cueDist = cueP >= 0.9 ? "within arm's reach" : cueP >= 0.6 ? 'close' : 'a few steps away';

                  $('mode').textContent = (s.context || '—') + ' mode';
                  $('uptime').textContent = 'up ' + fmtDur(s.uptimeS || 0);

                  // Stages
                  $('st1v').textContent = (s.frames || 0) + ' frames · camera ' + String(s.camHealth || '?').toLowerCase();
                  $('st2v').textContent = dets.length + ' object' + (dets.length === 1 ? '' : 's') + ' · ' + (s.inferMs || 0) + ' ms';
                  $('st3v').textContent = near ? 'nearest object at closeness ' + near.prox : 'no object to measure';
                  $('st4v').textContent = HAZ[s.hazardState] || 'Not checked yet';
                  $('st5v').textContent = s.cueLabel ? (s.cueLabel + ' ' + (s.cueDir === 'L' ? 'left' : s.cueDir === 'R' ? 'right' : 'centre') + ', ' + cueDist) : 'Nothing to report';
                  $('st6v').textContent = s.lastSpeech ? '“' + trunc(s.lastSpeech, 90) + '”' : 'Silent so far';

                  // Why panel
                  const why = [];
                  if (s.camHealth && s.camHealth !== 'OK' && s.camHealth !== 'DIM') {
                    why.push('The camera is blocked or misaligned, so the app does not trust what it sees and has gone quiet about objects.');
                  } else if (s.cueLabel) {
                    why.push('The most important thing right now is a <b>' + esc(s.cueLabel) + '</b> ' + cueSide + ', ' + cueDist + '. It is reported first because it is the closest object in the path.');
                  } else {
                    why.push('No object needs a warning right now, so the app stays quiet until something changes.');
                  }
                  if (s.hazardState && s.hazardState !== 'SAFE') {
                    why.push('Hazard check: <b>' + esc(HAZ[s.hazardState] || s.hazardState) + '</b>. This overrides ordinary object talk.');
                  }
                  why.push(s.context === 'walking'
                    ? 'Walking mode: the app speaks on its own every few seconds and beeps loudly for very close objects or a blocked path.'
                    : 'The app is in ' + esc(s.context || 'an') + ' mode: it speaks mainly when asked, and beeps only in walking mode.');
                  $('why').innerHTML = why.map(w => '<li>' + w + '</li>').join('');

                  // Performance
                  $('fps').textContent = fpsVal ? fpsVal.toFixed(1) + ' fps' : '—';
                  $('p90').textContent = (s.p90InferMs != null ? s.p90InferMs + ' ms' : '—');
                  $('thermal').textContent = s.thermalTier || '—';
                  $('policy').textContent = s.perfPolicy || '—';
                  $('batt').textContent = s.battTempC != null ? s.battTempC + ' °C' : '—';
                  $('headroom').textContent = s.thermalHeadroom != null ? Number(s.thermalHeadroom).toFixed(2) : '—';
                  $('steps').textContent = s.steps != null ? s.steps : '—';
                  $('memory').textContent = s.memoryObjects != null ? s.memoryObjects : '—';
                  $('sonify').textContent = s.sonifying ? 'on' : 'off';
                  drawSpark();

                  // Timeline
                  const evs = s.events || [];
                  $('events').innerHTML = evs.length
                    ? evs.map(e => '<div class="ev"><span class="chip k-' + esc(e.kind) + '">' + esc(e.kind) + '</span>' +
                        '<span class="txt">' + esc(e.text) + '</span><span class="ago">' + fmtAgo(e.ageS || 0) + '</span></div>').join('')
                    : '<div class="ev"><span class="txt">No events yet. Speech, beeps, hazard and mode changes appear here.</span></div>';

                  drawBoxes(dets);
                }

                function drawSpark() {
                  const c = $('spark');
                  const w = c.clientWidth, h = c.clientHeight;
                  if (!w || !h) return;
                  c.width = w; c.height = h;
                  const g = c.getContext('2d');
                  g.clearRect(0, 0, w, h);
                  if (inferHist.length < 2) return;
                  const max = Math.max(500, ...inferHist);
                  const y = v => h - (v / max) * (h - 8) - 4;
                  g.strokeStyle = '#f59e0b88'; g.setLineDash([4, 4]); g.lineWidth = 1;
                  g.beginPath(); g.moveTo(0, y(400)); g.lineTo(w, y(400)); g.stroke(); g.setLineDash([]);
                  g.strokeStyle = '#3b82f6'; g.lineWidth = 2; g.beginPath();
                  inferHist.forEach((v, i) => {
                    const x = i * (w / (SPARK_N - 1));
                    if (i) g.lineTo(x, y(v)); else g.moveTo(x, y(v));
                  });
                  g.stroke();
                }

                function drawBoxes(dets) {
                  const c = $('overlay');
                  const w = c.clientWidth, h = c.clientHeight;
                  if (!w || !h) return;
                  c.width = w; c.height = h;
                  const g = c.getContext('2d');
                  g.clearRect(0, 0, w, h);
                  const img = $('cam');
                  if (!img.naturalWidth || !img.naturalHeight) return;
                  const sc = Math.min(w / img.naturalWidth, h / img.naturalHeight);
                  const dw = img.naturalWidth * sc, dh = img.naturalHeight * sc;
                  const ox = (w - dw) / 2, oy = (h - dh) / 2;
                  g.font = 'bold 12px sans-serif';
                  dets.forEach(d => {
                    if (!d.box) return;
                    const l = d.box[0], t = d.box[1], r = d.box[2], b = d.box[3];
                    const p = parseFloat(d.prox) || 0;
                    const col = p >= 0.9 ? '#ef4444' : p >= 0.6 ? '#f59e0b' : '#3b82f6';
                    g.strokeStyle = col; g.lineWidth = 3;
                    g.strokeRect(ox + l * dw, oy + t * dh, (r - l) * dw, (b - t) * dh);
                    const txt = (d.label || 'object') + '  ' + Math.round(p * 100) + '%';
                    const tw = g.measureText(txt).width + 10;
                    g.fillStyle = col; g.fillRect(ox + l * dw, oy + t * dh - 18, tw, 18);
                    g.fillStyle = '#0b0f14'; g.fillText(txt, ox + l * dw + 5, oy + t * dh - 4);
                  });
                }

                function tour() {
                  if (tourTimer) {
                    clearInterval(tourTimer); tourTimer = null;
                    document.querySelectorAll('.stage').forEach(e => e.classList.remove('pulse'));
                    $('tourline').textContent = '';
                    document.getElementById('tourbtn').textContent = 'Play pipeline tour';
                    return;
                  }
                  tourIdx = 0;
                  document.getElementById('tourbtn').textContent = 'Stop tour';
                  const step = () => {
                    document.querySelectorAll('.stage').forEach(e => e.classList.remove('pulse'));
                    document.getElementById('st' + (tourIdx % 6 + 1)).classList.add('pulse');
                    $('tourline').textContent = TOUR[tourIdx % 6];
                    tourIdx++;
                  };
                  step();
                  tourTimer = setInterval(step, 2000);
                }

                async function tick() {
                  try {
                    const r = await fetch('/state.json', { cache: 'no-store' });
                    const s = await r.json();
                    $('conn').className = 'pill live'; $('conn').textContent = 'LIVE';
                    render(s);
                  } catch (e) {
                    $('conn').className = 'pill off'; $('conn').textContent = 'OFFLINE — check the phone is on the same network';
                  }
                  setTimeout(tick, 400);
                }

                // Live MJPEG stream: hide the placeholder once frames arrive; retry if the stream drops.
                $('cam').onload = () => { $('camnone').style.display = 'none'; };
                $('cam').onerror = () => {
                  $('camnone').style.display = 'flex';
                  setTimeout(() => { $('cam').src = '/stream.mjpg?t=' + Date.now(); }, 2000);
                };
                tick();
              </script>
            </body></html>
        """.trimIndent()
    }
}
