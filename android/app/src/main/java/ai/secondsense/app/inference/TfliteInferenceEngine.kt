package ai.secondsense.app.inference

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import ai.secondsense.app.inference.decode.CocoLabels
import ai.secondsense.app.inference.decode.DepthSampler
import ai.secondsense.app.inference.decode.DepthTemporalSmoother
import ai.secondsense.app.inference.decode.EdgeLattice
import ai.secondsense.app.inference.decode.GroundPlaneAnalyzer
import ai.secondsense.app.inference.decode.GroundView
import ai.secondsense.app.inference.decode.HazardStateMachine
import ai.secondsense.app.inference.decode.MotionTracker
import ai.secondsense.app.inference.decode.OpticalFlow
import ai.secondsense.app.inference.decode.Preprocess
import ai.secondsense.app.inference.decode.RawEvidence
import ai.secondsense.app.inference.decode.RawTensor
import ai.secondsense.app.inference.decode.SceneAnalyzer
import ai.secondsense.app.inference.decode.TraversableCorridor
import ai.secondsense.app.inference.decode.YoloDecoder
import ai.secondsense.app.sensors.ImuTracker
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * The real-model TEST-PATH engine: runs YOLOv11 + Depth-Anything-V2 as .tflite on
 * CPU/XNNPACK (or GPU delegate, opt-in), entirely on-device. Behind the SAME
 * [InferenceEngine] seam as the mock, so MainActivity swaps by one line and the whole
 * sonification stack downstream is untouched.
 *
 * DIVISION OF LABOR (the point of this design): this class does only the runtime-specific
 * part — load the .tflite, run it, extract raw float tensors. Everything after that is the
 * SHARED decode layer (Preprocess / YoloDecoder / DepthSampler / MotionTracker), which the
 * future QnnInferenceEngine will call identically. So when the NPU binaries land, that
 * engine reuses this exact fusion logic; only the "run the model" lines differ.
 *
 * MODELS: place the exports at
 *   app/src/main/assets/models/yolov11_det.tflite
 *   app/src/main/assets/models/depth_anything_v2.tflite
 * and add `androidResources { noCompress += "tflite" }` (see build.gradle) so they can be
 * memory-mapped. If a model is missing, initialize() throws with a clear message; the
 * EngineConfig factory falls back to the mock so the app still runs.
 *
 * SHAPE-GUARD: initialize() logs every input/output tensor's shape + dtype under the tag
 * "SecondSense/tflite". Watch logcat on the first run — those lines tell you the true YOLO
 * output layout and depth map dims, which is how you confirm (or adjust) the decoder
 * assumptions without the model in hand.
 */
class TfliteInferenceEngine(
    private val context: Context,
    /** V3 drop-off plan §1/§2 — optional so every existing construction site (and MockEngine-
     * style tests) keeps working; without it the hazard fusion pipeline uses a fixed default
     * corridor (TraversableCorridor.DEFAULT) instead of an IMU-stabilized one. */
    private val imuTracker: ImuTracker? = null,
    private val yoloAsset: String = "models/yolov11_det.tflite",
    private val depthAsset: String = "models/depth_anything_v2.tflite",
    private val useGpu: Boolean = false,        // opt-in; see build.gradle for the dep + import
    private val numThreads: Int = 4,
    // Lowered to 0.25f so smaller/distant everyday objects (e.g. bottles, bags) are not
    // dropped prematurely while MotionTracker + PriorityEngine filter transient noise.
    private val confThreshold: Float = 0.25f,
    private val iouThreshold: Float = 0.50f,
    private val redProximityFloor: Float = 0.80f, // depth-only RED trigger (matches PANIC_PROXIMITY)
) : InferenceEngine {

    override val name: String = "tflite:yolov11+depth"
    override val isReady: Boolean get() = ready

    private var yolo: Interpreter? = null
    private var depth: Interpreter? = null
    private var stairs: StairsDetector? = null // null unless StairsDetector.ENABLED and the asset exists

    private var yoloInputSize = 640
    private var depthInputW = 518
    private var depthInputH = 518
    private var depthChannelsFirst = false
    private val depthSampler = DepthSampler()
    // Research candidate (secondsense_research_candidates_v1.md §2) — EMA-smooths the raw
    // depth map across consecutive depth-inference runs before anything else touches it.
    private val depthSmoother = DepthTemporalSmoother()
    // Shared with QnnInferenceEngine: per-frame ego-motion (Lucas-Kanade) + the V3 drop-off
    // hazard fusion (EdgeLattice + GroundPlaneAnalyzer.depthEvidence + object-mask suppression
    // -> HazardStateMachine) + the coarse moving/approaching annotation. hazardEveryN=2 runs
    // the expensive RANSAC/Hough parts every other frame; the state machine still ticks every
    // frame so its time-based decay is never skipped.
    private val sceneAnalyzer = SceneAnalyzer(imuTracker, hazardEveryN = 2)

    private val yoloLock = Any()
    private val depthLock = Any()

    @Volatile private var ready = false

    // reusable output holders, sized at init from the real tensor shapes
    private lateinit var yoloOutBuffers: Map<Int, ByteBuffer>
    private lateinit var yoloOutShapes: List<IntArray>
    private lateinit var yoloOutTypes: List<DataType>
    private lateinit var depthOutBuffer: ByteBuffer
    private lateinit var depthOutShape: IntArray
    private var frameLog = 0L

    // PERF: try the NNAPI hardware delegate (offloads to the phone's NPU/GPU/DSP) with a
    // clean fall-back to CPU/XNNPACK. Kept so close() can release native handles.
    // PER-MODEL, not one shared flag: NNAPI on this test phone (MediaTek) saturates every
    // YOLO score at exactly 1.00 on the bigger yolo26s graph (confirmed: CPU/XNNPACK gives
    // correct 0.3-0.7 scores matching the offline debug_yolo.py reference; NNAPI does not —
    // a vendor NNAPI op-compatibility bug, not a decode bug). Depth was NEVER part of that
    // bug (unrelated graph, never touched), so it stays on NNAPI for speed. On the real
    // target (iQOO 15 / Snapdragon 8 Elite), the plan is to bypass generic NNAPI entirely
    // via the native QNN path (QnnInferenceEngine) — Qualcomm's own cloud profiling already
    // showed this exact yolo26s model running in 5.3ms with clean accuracy on that chipset,
    // so this CPU fallback is a TEST-PHONE-ONLY workaround, not the production plan.
    private val useNnapiYolo = false
    // Was `true` "for speed" on a MediaTek test phone. On the iQOO 15 (vivo) NNAPI silently
    // routes the depth graph through a slow reference path — measured ~2.5 s PER FRAME, which
    // freezes the whole cue pipeline. CPU/XNNPACK is ~10x faster here. The real fast path is
    // the QNN NPU build (-PenableQnnNative); this keeps the plain TFLite build usable.
    private val useNnapiDepth = false
    private val useGpuDepth = true
    private val nnapiDelegates = mutableListOf<NnApiDelegate>()
    private val gpuDelegates = mutableListOf<GpuDelegate>()

    // PERF: depth is the heavy model; run it every Nth frame and reuse the last map in
    // between so YOLO (detection + pan) stays responsive. Proximity changes slowly enough
    // that reusing a 1-frame-old depth map is imperceptible.
    @Volatile private var depthEveryN = 2
    private var depthTick = 0L
    @Volatile private var lastDepthFrame: DepthSampler.Frame? = null
    @Volatile private var lastDepthAtMs: Long = 0L
    private val depthBusy = AtomicBoolean(false)
    private val depthExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ss-depth").apply { isDaemon = true }
    }
    @Volatile private var lastDebugRawCenterProx: Float? = null
    @Volatile private var lastDebugSmoothedCenterProx: Float? = null

    // Ego-motion (Lucas-Kanade) state: previous downsampled grayscale frame. Small resolution
    // keeps flow tracking cheap — validated offline that this is plenty for frame-to-frame
    // ego-motion estimation at normal walking pace.
    private var prevGray: FloatArray? = null

    /**
     * DEBUG ONLY (DebugActivity): isolate one model at a time so a bad label or a bad
     * proximity reading can be pinned to YOLO vs depth instead of guessed at from the
     * fused output. Public + volatile so the debug UI can flip it live. Defaults to FULL
     * so nothing about the normal app path changes.
     */
    enum class DebugMode { FULL, YOLO_ONLY, DEPTH_ONLY }
    @Volatile var debugMode: DebugMode = DebugMode.FULL

    override fun initialize() {
        if (ready) return

        yolo = buildInterpreter(loadModel(yoloAsset), "yolo", useNnapiYolo, useGpu = false, threads = numThreads)
        // Build depth on depthExecutor so any thread-affine GPU delegate shares the exact
        // OpenGL/OpenCL context thread that executes depth inference.
        depth = depthExecutor.submit<Interpreter> {
            buildInterpreter(loadModel(depthAsset), "depth", useNnapiDepth, useGpu = useGpuDepth, threads = 4)
        }.get()

        stairs = StairsDetector.tryCreate(context)

        // YOLO input side length from the real input tensor (square assumed).
        yolo!!.getInputTensor(0).shape().let { s ->
            // NHWC [1,H,W,3] or NCHW [1,3,H,W]; take the spatial dim.
            yoloInputSize = if (s.size == 4 && s[3] == 3) s[1] else if (s.size == 4) s[2] else 640
        }

        // Pre-size YOLO output byte buffers from the REAL per-tensor byte size + dtype. The
        // classes tensor is UINT8 (1 byte/elem), not FLOAT32 — sizing everything as *4 and
        // reading as floats mangles the class indices, so use tensor.numBytes()/dataType().
        val yCount = yolo!!.outputTensorCount
        yoloOutShapes = (0 until yCount).map { yolo!!.getOutputTensor(it).shape() }
        yoloOutTypes = (0 until yCount).map { yolo!!.getOutputTensor(it).dataType() }
        yoloOutBuffers = (0 until yCount).associateWith { i ->
            ByteBuffer.allocateDirect(yolo!!.getOutputTensor(i).numBytes()).order(ByteOrder.nativeOrder())
        }

        depth!!.getInputTensor(0).shape().let { s ->
            if (s.size == 4 && s[1] == 3) {
                depthChannelsFirst = true
                depthInputH = s[2]
                depthInputW = s[3]
            } else if (s.size == 4 && s[3] == 3) {
                depthChannelsFirst = false
                depthInputH = s[1]
                depthInputW = s[2]
            }
        }
        depthOutShape = depth!!.getOutputTensor(0).shape()
        depthOutBuffer = ByteBuffer.allocateDirect(depth!!.getOutputTensor(0).numBytes())
            .order(ByteOrder.nativeOrder())

        // Warm the interpreters BEFORE we flip `ready`. XNNPACK repacks weights and allocates
        // all its partition buffers on the FIRST inference — ~2 s for the 518x518 depth graph
        // on this SoC. Paid here on the init thread (infer() safely returns empty frames
        // meanwhile) instead of freezing the user's first ~30 walking frames.
        warmup()

        ready = true
        Log.i(TAG, "ready. yoloInput=$yoloInputSize outShapes=${yoloOutShapes.joinToString { it.joinToString("x") }} " +
            "depthShape=${depthOutShape.joinToString("x")}")
    }

    /** Warm up YOLO synchronously (fast); depth runs asynchronously so startup never stalls. */
    private fun warmup() {
        val started = System.nanoTime()
        runCatching {
            val blank = Bitmap.createBitmap(yoloInputSize, yoloInputSize, Bitmap.Config.ARGB_8888)
            val y = yolo!!
            val ylb = Preprocess.letterbox(blank, yoloInputSize, normalizeTo01 = true)
            yoloOutBuffers.values.forEach { it.rewind() }
            y.runForMultipleInputsOutputs(arrayOf<Any>(ylb.buffer), yoloOutBuffers.mapValues { it.value as Any })
            blank.recycle()
        }.onFailure { Log.w(TAG, "warmup skipped: ${it.message}") }
        Log.i(TAG, "yolo warmup done in ${(System.nanoTime() - started) / 1_000_000}ms")
    }

    override fun infer(frame: Bitmap, centerCrop: Boolean): FrameResult {
        // Not ready yet (models still loading on the init thread): return an empty,
        // non-crashing frame so the camera loop and mock-free warmup behave.
        if (!ready) {
            return FrameResult(emptyList(), frame.width, frame.height, 0L, depthAvailable = false)
        }
        val y = yolo!!; val dpt = depth!!
        val started = System.nanoTime()

        // --- YOLO --- (skipped in DEPTH_ONLY debug mode)
        val rawDets = synchronized(yoloLock) {
            val yCur = yolo
            if (!ready || yCur == null || debugMode == DebugMode.DEPTH_ONLY) {
                emptyList()
            } else {
                val lb = Preprocess.letterbox(frame, yoloInputSize, normalizeTo01 = true)
                yoloOutBuffers.values.forEach { it.rewind() }
                yCur.runForMultipleInputsOutputs(arrayOf<Any>(lb.buffer), yoloOutBuffers.mapValues { it.value as Any })
                val yoloTensors = yoloOutShapes.mapIndexed { i, shape -> toRawTensor(yoloOutBuffers[i]!!, shape, yoloOutTypes[i]) }
                YoloDecoder.decode(yoloTensors, lb, confThreshold, iouThreshold)
            }
        }

        // --- Depth (heavy: run asynchronously off the YOLO loop, reuse latest map in between) ---
        val wantDepth = debugMode != DebugMode.YOLO_ONLY &&
            (lastDepthFrame == null || (depthTick++ % depthEveryN.coerceAtLeast(1) == 0L))
        if (debugMode == DebugMode.YOLO_ONLY) {
            lastDebugRawCenterProx = null
            lastDebugSmoothedCenterProx = null
            depthSmoother.reset()
        } else if (wantDepth && depthBusy.compareAndSet(false, true)) {
            val copy = runCatching {
                frame.copy(frame.config ?: Bitmap.Config.ARGB_8888, false)
            }.getOrNull()
            if (copy == null) {
                depthBusy.set(false)
            } else {
                depthExecutor.execute {
                    try {
                        val dStarted = System.nanoTime()
                        val depthLb = Preprocess.letterboxRect(
                            copy, depthInputW, depthInputH,
                            normalizeTo01 = true,
                            channelsFirst = depthChannelsFirst,
                            imageNetNorm = depthChannelsFirst,
                        )
                        synchronized(depthLock) {
                            val dCur = depth
                            if (ready && dCur != null) {
                                depthOutBuffer.rewind()
                                dCur.run(depthLb.buffer, depthOutBuffer)
                                val rawDepth = toRawTensor(depthOutBuffer, depthOutShape, DataType.FLOAT32)
                                val rawFrameForDebug = depthSampler.parse(rawDepth)
                                lastDebugRawCenterProx = depthSampler.proximityFor(rawFrameForDebug, BBox(0.42f, 0.42f, 0.58f, 0.58f))
                                val smoothedDepth = RawTensor(depthSmoother.smooth(rawDepth.data), rawDepth.shape)
                                val parsed = depthSampler.parse(smoothedDepth)
                                lastDebugSmoothedCenterProx = depthSampler.proximityFor(parsed, BBox(0.42f, 0.42f, 0.58f, 0.58f))
                                lastDepthFrame = parsed
                                lastDepthAtMs = System.currentTimeMillis()
                                Log.i(TAG, "depth frame updated in ${(System.nanoTime() - dStarted) / 1_000_000}ms")
                            }
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "async depth failed: ${t.message}")
                    } finally {
                        runCatching { copy.recycle() }
                        depthBusy.set(false)
                    }
                }
            }
        }
        val depthAgeMs = if (lastDepthAtMs > 0L) (System.currentTimeMillis() - lastDepthAtMs).coerceAtLeast(0L) else Long.MAX_VALUE
        val depthStale = lastDepthFrame == null || depthAgeMs > 8_000L
        val depthFrame: DepthSampler.Frame = if (debugMode == DebugMode.YOLO_ONLY || depthStale) {
            DepthSampler.Frame(FloatArray(0), 0, 0, 0f, 0f)
        } else {
            lastDepthFrame ?: DepthSampler.Frame(FloatArray(0), 0, 0, 0f, 0f)
        }

        // --- fuse: attach proximity + distance category + depth confidence to each detection ---
        val baseDepthConf = depthSampler.confidenceOf(depthFrame)
        val depthConf = when {
            !depthFrame.valid -> 0f
            depthAgeMs <= 4_000L -> baseDepthConf
            depthAgeMs < 8_000L -> baseDepthConf * (1f - (depthAgeMs - 4_000L) / 4_000f)
            else -> 0f
        }
        fun toDetection(label: String?, score: Float, box: ai.secondsense.app.inference.BBox): Detection {
            val prox = depthSampler.proximityFor(depthFrame, box)
            return Detection(
                label = label,
                score = score,
                box = box,
                proximity = prox,
                // approaching/moving filled by MotionTracker below.
                tier = ConfidenceTier.WHITE, // real tier is DERIVED downstream by TierClassifier
                distanceCategory = DistanceCategory.from(prox, depthFrame.valid, depthConf),
                depthConfidence = depthConf,
            )
        }
        val stairDets: List<YoloDecoder.RawDet> =
            if (debugMode == DebugMode.DEPTH_ONLY) emptyList()
            else stairs?.detect(frame, confThreshold, iouThreshold) ?: emptyList()
        var detections = rawDets.map { rd ->
            toDetection(CocoLabels.nameForIndex(rd.cocoIndex)?.let { CocoLabels.toIconVocab(it) }, rd.score, rd.box)
        } + stairDets.map { toDetection("stairs", it.score, it.box) }

        // RED-tier honesty (§5.3): if YOLO saw nothing but depth shows something close in
        // the center, emit ONE identity-less detection so the system says "something's
        // there, I can't name it" instead of going silent.
        if (detections.isEmpty()) {
            depthSampler.nearestCenterRegion(depthFrame, redProximityFloor)?.let { (box, prox) ->
                detections = listOf(
                    Detection(
                        label = null,
                        score = 0f,
                        box = box,
                        proximity = prox,
                        tier = ConfidenceTier.RED,
                        distanceCategory = DistanceCategory.from(prox, depthFrame.valid, depthConf),
                        depthConfidence = depthConf,
                    )
                )
            }
        }

        // Per-frame ego-motion (Lucas-Kanade) + V3 drop-off hazard fusion + coarse
        // moving/approaching annotation — shared with QnnInferenceEngine, throttled inside.
        val scene = sceneAnalyzer.analyze(frame, depthFrame, detections)
        detections = scene.detections

        // center-crop filter — mirror the mock/contract: flow mode keeps only centered.
        val visible = if (centerCrop) detections.filter { abs(it.box.centerX - 0.5f) <= 0.15f } else detections

        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        // Throttled on-device sanity log: confirms the full pipeline runs and class indices
        // decode sanely (a real label, not garbage) now that dtype is handled.
        if (++frameLog % 30 == 0L) {
            val detSummary = visible.take(5).joinToString(" | ") {
                "${it.label ?: "unk"} s=${"%.2f".format(it.score)} prox=${"%.2f".format(it.proximity)}"
            }.ifEmpty { "(none)" }
            Log.i(TAG, "frame#$frameLog dets=${visible.size} hazard=${scene.hazardState} ${elapsedMs}ms :: $detSummary")
        }
        return FrameResult(
            detections = visible,
            frameWidth = frame.width,
            frameHeight = frame.height,
            inferenceMillis = elapsedMs,
            depthAvailable = depthFrame.valid,
            // V2's dropOff/dropOffRowFraction (defaults false/null) are no longer computed —
            // removed per explicit user request; V3's hazardState/etc below are now the sole
            // drop-off signal. See the class-level doc comment on groundPlaneAnalyzer.
            debugRawCenterProximity = lastDebugRawCenterProx,
            debugSmoothedCenterProximity = lastDebugSmoothedCenterProx,
            debugEgoMotionX = scene.egoMotionX,
            debugEgoMotionY = scene.egoMotionY,
            hazardState = scene.hazardState,
            hazardConfidence = scene.hazardConfidence,
            hazardUrgency = scene.hazardUrgency,
            hazardFirstEdgeY = scene.hazardFirstEdgeY,
            settledObject = scene.settledObject,
            cameraHealth = scene.cameraHealth,
            depthConfidence = depthConf,
        )
    }

    override fun close() {
        ready = false
        depthExecutor.shutdownNow()
        runCatching { depthExecutor.awaitTermination(3, TimeUnit.SECONDS) }
        synchronized(yoloLock) {
            yolo?.close(); yolo = null
        }
        synchronized(depthLock) {
            depth?.close(); depth = null
        }
        nnapiDelegates.forEach { runCatching { it.close() } }
        nnapiDelegates.clear()
        gpuDelegates.forEach { runCatching { it.close() } }
        gpuDelegates.clear()
        lastDepthFrame = null
        lastDepthAtMs = 0L
        depthSmoother.reset()
        sceneAnalyzer.reset()
    }

    override fun setDepthEveryN(n: Int) { depthEveryN = n.coerceIn(1, 12) }
    override fun setHazardEveryN(n: Int) { sceneAnalyzer.hazardEveryN = n.coerceIn(0, 12) }

    // ---- helpers -----------------------------------------------------------

    /**
     * Build an Interpreter, preferring the NNAPI hardware delegate (NPU/GPU/DSP) and falling
     * back to CPU/XNNPACK if the device/model rejects it — so a flaky vendor NNAPI never
     * breaks the demo, it just runs slower. Logs which path each model took.
     */
    private fun buildInterpreter(
        model: ByteBuffer,
        tag: String,
        useNnapi: Boolean,
        useGpu: Boolean = false,
        threads: Int = numThreads,
    ): Interpreter {
        if (useGpu) {
            try {
                val optsBuilder = GpuDelegate.Options().setPrecisionLossAllowed(true)
                val delegate = GpuDelegate(optsBuilder)
                val opts = Interpreter.Options().apply { addDelegate(delegate) }
                val itp = Interpreter(model, opts)
                gpuDelegates.add(delegate)
                Log.i(TAG, "$tag: using GPU hardware delegate (FP16)")
                logIo(tag, itp)
                return itp
            } catch (t: Throwable) {
                Log.w(TAG, "$tag: GPU delegate failed (${t.message}); falling back")
            }
        }
        if (useNnapi) {
            try {
                val delegate = NnApiDelegate()
                val opts = Interpreter.Options().apply { setNumThreads(threads); addDelegate(delegate) }
                val itp = Interpreter(model, opts)
                nnapiDelegates.add(delegate)
                Log.i(TAG, "$tag: using NNAPI hardware delegate")
                logIo(tag, itp)
                return itp
            } catch (t: Throwable) {
                Log.w(TAG, "$tag: NNAPI delegate failed (${t.message}); falling back to CPU/XNNPACK")
            }
        }
        val opts = Interpreter.Options().apply {
            setNumThreads(threads)
        }
        return try {
            val itp = Interpreter(model, opts)
            Log.i(TAG, "$tag: using CPU/XNNPACK ($threads threads)")
            logIo(tag, itp)
            itp
        } catch (t: Throwable) {
            Log.w(TAG, "$tag: XNNPACK init failed (${t.message}); retrying with useXNNPACK=false")
            val noXnnOpts = Interpreter.Options().apply {
                setNumThreads(threads)
                setUseXNNPACK(false)
            }
            val itp = Interpreter(model, noXnnOpts)
            Log.i(TAG, "$tag: using CPU without XNNPACK ($threads threads)")
            logIo(tag, itp)
            itp
        }
    }

    private fun depthInputSize(dpt: Interpreter): Int {
        val s = dpt.getInputTensor(0).shape()
        return if (s.size == 4 && s[3] == 3) s[1] else if (s.size == 4) s[2] else 518
    }

    /**
     * Read a directly-allocated output buffer into a flat float RawTensor, honoring the real
     * tensor dtype. YOLO's class tensor is UINT8; scores/boxes/depth are FLOAT32 — reading a
     * UINT8 tensor as floats (the old behavior) produced garbage class indices.
     */
    private fun toRawTensor(buf: ByteBuffer, shape: IntArray, dtype: DataType): RawTensor {
        buf.rewind()
        val n = numElements(shape)
        val out = FloatArray(n)
        when (dtype) {
            DataType.FLOAT32 -> buf.asFloatBuffer().get(out)
            DataType.UINT8 -> for (i in 0 until n) out[i] = (buf.get().toInt() and 0xFF).toFloat()
            DataType.INT8 -> for (i in 0 until n) out[i] = buf.get().toFloat()
            DataType.INT32 -> { val ib = buf.asIntBuffer(); for (i in 0 until n) out[i] = ib.get().toFloat() }
            DataType.INT64 -> { val lb = buf.asLongBuffer(); for (i in 0 until n) out[i] = lb.get().toFloat() }
            else -> buf.asFloatBuffer().get(out) // best-effort for any other float-like type
        }
        return RawTensor(out, shape)
    }

    private fun numElements(shape: IntArray): Int = shape.fold(1) { a, b -> a * b }

    private fun loadModel(asset: String): ByteBuffer {
        context.assets.openFd(asset).use { fd ->
            fd.createInputStream().channel.use { ch ->
                return ch.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }
    }

    private fun logIo(tag: String, itp: Interpreter) {
        for (i in 0 until itp.inputTensorCount) {
            val t = itp.getInputTensor(i)
            Log.i(TAG, "$tag input[$i] ${t.shape().joinToString("x")} ${t.dataType()}")
        }
        for (i in 0 until itp.outputTensorCount) {
            val t = itp.getOutputTensor(i)
            Log.i(TAG, "$tag output[$i] ${t.shape().joinToString("x")} ${t.dataType()}")
        }
    }

    private companion object {
        const val TAG = "SecondSense/tflite"
        const val FLOW_GRAY_W = 160
        const val FLOW_GRAY_H = 120
    }
}
