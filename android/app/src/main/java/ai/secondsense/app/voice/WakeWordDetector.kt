package ai.secondsense.app.voice

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * Phase 4 — "Hey Third Eye" keyword spotting (sherpa-onnx KWS, offline, on-device).
 * Fed with the mic PCM that HazardSoundDetector already captures, so there is no second AudioRecord.
 * Model files and keywords live in assets/kws/. If the native model fails to load, [feed] does nothing.
 */
class WakeWordDetector(context: Context, private val onWake: () -> Unit) {
    private val spotter: KeywordSpotter? = runCatching {
        KeywordSpotter(
            assetManager = context.assets,
            config = KeywordSpotterConfig(
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "kws/encoder.onnx",
                        decoder = "kws/decoder.onnx",
                        joiner = "kws/joiner.onnx",
                    ),
                    tokens = "kws/tokens.txt",
                    modelType = "zipformer2",
                ),
                keywordsFile = "kws/keywords.txt",
            ),
        )
    }.onFailure { Log.w(TAG, "wake word init failed: ${it.message}") }.getOrNull()

    private val stream: OnlineStream? = spotter?.createStream()

    /** Feed one chunk of 16 kHz mono float PCM. Calls [onWake] once per detected phrase. */
    @Synchronized
    fun feed(pcm: FloatArray) {
        val sp = spotter ?: return
        val s = stream ?: return
        s.acceptWaveform(pcm, SAMPLE_RATE)
        while (sp.isReady(s)) sp.decode(s)
        if (sp.getResult(s).keyword.isNotBlank()) {
            sp.reset(s)
            Log.i(TAG, "wake word detected")
            onWake()
        }
    }

    private companion object {
        const val TAG = "SecondSense/wake"
        const val SAMPLE_RATE = 16000
    }
}
