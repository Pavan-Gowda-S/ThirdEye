package ai.secondsense.app.perception

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * Offline Kannada OCR (ML Kit does not bundle Kannada script). Tesseract LSTM with
 * `kan.traineddata` (tessdata_fast, from the official tesseract-ocr repo) shipped in
 * `assets/tessdata/`. Copied once to private storage because Tesseract needs a real file path.
 */
interface KannadaOcrEngine {
    fun isReady(): Boolean
    fun recognize(bitmap: Bitmap): String?
    fun statusMessage(): String
}

class TesseractKannadaOcrEngine(private val context: Context) : KannadaOcrEngine {
    // Tesseract's datapath is the PARENT of the `tessdata` directory.
    private val dataRoot = File(context.filesDir, "tesseract")
    private val trainedData = File(File(dataRoot, "tessdata"), "kan.traineddata")

    // TessBaseAPI is not thread-safe; all access goes through this lock.
    private val lock = Any()
    private var api: TessBaseAPI? = null
    private var initError: String? = null

    private fun installTrainedData(): Boolean {
        if (trainedData.exists() && trainedData.length() > 0) return true
        return try {
            trainedData.parentFile?.mkdirs()
            context.assets.open("tessdata/kan.traineddata").use { input ->
                trainedData.outputStream().use { input.copyTo(it) }
            }
            true
        } catch (e: Exception) {
            initError = "could not install kan.traineddata: ${e.message}"
            false
        }
    }

    /** Initializes once; returns the API or null (reason kept in [initError]). */
    private fun ensureApi(): TessBaseAPI? = synchronized(lock) {
        api?.let { return it }
        if (initError != null) return null
        if (!installTrainedData()) return null
        try {
            val t = TessBaseAPI()
            if (t.init(dataRoot.absolutePath, "kan")) {
                api = t
                t
            } else {
                t.recycle()
                initError = "Tesseract rejected kan.traineddata"
                null
            }
        } catch (e: Throwable) {
            initError = "Tesseract native init failed: ${e.message}"
            null
        }
    }

    override fun isReady(): Boolean = ensureApi() != null

    override fun recognize(bitmap: Bitmap): String? {
        val t = ensureApi() ?: return null
        return synchronized(lock) {
            try {
                t.setImage(bitmap)
                val text = t.utF8Text?.trim()
                t.clear()
                text?.takeIf { it.isNotEmpty() }
            } catch (e: Exception) {
                initError = "Kannada OCR failed on a frame: ${e.message}"
                null
            }
        }
    }

    override fun statusMessage(): String {
        if (isReady()) return "Kannada offline OCR ready (Tesseract, kan.traineddata)."
        return initError ?: "Kannada offline OCR is not initialized yet."
    }
}
