package ai.secondsense.app.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer as SysSpeechRecognizer
import android.util.Log
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class AndroidSpeechRecognizer(
    context: Context,
    private val onMicReady: (() -> Unit)? = null,
) : SpeechRecognizer {

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var available = false
    private val unavailableTags = Collections.synchronizedSet(HashSet<String>())

    override fun selfCaptures(): Boolean = true

    override fun isReady(): Boolean = available

    override fun initialize() {
        available = try {
            SysSpeechRecognizer.isRecognitionAvailable(appContext) ||
                (Build.VERSION.SDK_INT >= 33 &&
                    SysSpeechRecognizer.isOnDeviceRecognitionAvailable(appContext))
        } catch (t: Throwable) {
            Log.w(TAG, "availability check failed: ${t.message}"); false
        }
        Log.i(TAG, "ready=$available")
    }

    override fun transcribe(pcm: ShortArray, sampleRate: Int): String? =
        transcribeWithStatus(pcm, sampleRate, "en-IN").transcript

    override fun transcribeWithStatus(
        pcm: ShortArray,
        sampleRate: Int,
        languageTag: String,
    ): RecognitionOutcome {
        if (!available) return RecognitionOutcome(null, VoiceCaptureStatus.NOT_READY)
        val effectiveTag = if (languageTag in unavailableTags && languageTag != "en-US") "en-US" else languageTag
        // Every en-US result below is a fallback from the requested tag; say so to the caller.
        val fellBack = languageTag.takeIf { it != "en-US" }

        val first = runOnce(effectiveTag, preferOnDevice = true)
        if (first.status == VoiceCaptureStatus.NETWORK_OR_PACK_MISSING &&
            (first.errorCode == SysSpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                first.errorCode == SysSpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        ) {
            unavailableTags.add(effectiveTag)
            if (effectiveTag != "en-US") {
                Log.i(TAG, "language $effectiveTag unavailable (err ${first.errorCode}); retrying with en-US")
                val fallback = runOnce("en-US", preferOnDevice = true)
                if (fallback.status == VoiceCaptureStatus.OK ||
                    (fallback.errorCode != SysSpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE &&
                        fallback.errorCode != SysSpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
                ) {
                    return fallback.copy(fellBackFrom = fellBack)
                }
            }
            Log.i(TAG, "on-device pack unavailable; retrying via standard recognizer")
            return runOnce("en-US", preferOnDevice = false).copy(fellBackFrom = fellBack)
        }
        return first.copy(fellBackFrom = fellBack?.takeIf { effectiveTag != languageTag })
    }

    private fun runOnce(languageTag: String, preferOnDevice: Boolean): RecognitionOutcome {
        val latch = CountDownLatch(1)
        val out = AtomicReference<String?>(null)
        val partialOut = AtomicReference<String?>(null)
        val errCode = AtomicInteger(0)
        val recRef = AtomicReference<SysSpeechRecognizer?>(null)

        main.post {
            val rec = try {
                if (preferOnDevice && Build.VERSION.SDK_INT >= 33 &&
                    SysSpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
                ) {
                    SysSpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                } else {
                    SysSpeechRecognizer.createSpeechRecognizer(appContext)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "create failed: ${t.message}")
                errCode.set(SysSpeechRecognizer.ERROR_CLIENT)
                latch.countDown()
                return@post
            }
            recRef.set(rec)
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) {
                    out.set(
                        results.getStringArrayList(SysSpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    )
                    latch.countDown()
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults?.getStringArrayList(SysSpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!p.isNullOrBlank()) partialOut.set(p)
                }
                override fun onError(error: Int) {
                    Log.w(TAG, "onError $error ($languageTag)")
                    errCode.set(error)
                    latch.countDown()
                }
                override fun onReadyForSpeech(params: Bundle?) {
                    onMicReady?.invoke()
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOnDevice)
            }
            try {
                rec.startListening(intent)
            } catch (t: Throwable) {
                Log.w(TAG, "startListening failed: ${t.message}")
                errCode.set(SysSpeechRecognizer.ERROR_CLIENT)
                latch.countDown()
            }
        }

        val got = try {
            latch.await(12, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            false
        }

        // Destroy synchronously on main thread BEFORE any retry so the next session never hits ERROR_RECOGNIZER_BUSY (11).
        val destroyLatch = CountDownLatch(1)
        main.post {
            recRef.getAndSet(null)?.let { runCatching { it.destroy() } }
            destroyLatch.countDown()
        }
        runCatching { destroyLatch.await(1, TimeUnit.SECONDS) }

        val finalOrPartial = out.get()?.takeIf { it.isNotBlank() } ?: partialOut.get()?.takeIf { it.isNotBlank() }
        if (finalOrPartial != null) {
            return RecognitionOutcome(finalOrPartial, VoiceCaptureStatus.OK)
        }
        if (!got) return RecognitionOutcome(null, VoiceCaptureStatus.TIMED_OUT)

        val code = errCode.get()
        val status = when (code) {
            SysSpeechRecognizer.ERROR_AUDIO,
            SysSpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceCaptureStatus.MIC_UNAVAILABLE
            SysSpeechRecognizer.ERROR_NETWORK,
            SysSpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SysSpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SysSpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> VoiceCaptureStatus.NETWORK_OR_PACK_MISSING
            SysSpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceCaptureStatus.TIMED_OUT
            else -> VoiceCaptureStatus.NO_MATCH
        }
        return RecognitionOutcome(null, status, code)
    }

    private companion object {
        const val TAG = "SecondSense/voice"
    }
}
