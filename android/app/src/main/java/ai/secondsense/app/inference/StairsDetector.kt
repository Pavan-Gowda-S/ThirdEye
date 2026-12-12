package ai.secondsense.app.inference

import ai.secondsense.app.inference.decode.Preprocess
import ai.secondsense.app.inference.decode.RawTensor
import ai.secondsense.app.inference.decode.YoloDecoder
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Stairs-only YOLO detector (yolo11n trained on the MIT-tagged obstacle set, one class).
 *
 * Off unless [ENABLED] is true AND `models/stairs_det.tflite` is in assets. Its boxes are
 * reported as label "stairs" next to the COCO detections. They do not replace the
 * depth-based drop-off logic or SafetyGate, which stay the authority on road crossings.
 * shortcut: CPU, FP32 only, 2 threads; add a delegate if the frame budget is missed.
 */
class StairsDetector private constructor(
    private val itp: Interpreter,
    private val size: Int,
    private val outBuffers: Map<Int, ByteBuffer>,
    private val outShapes: List<IntArray>,
) {
    /** Runs the model on one frame. Empty if nothing scores above [confThresh]. */
    @Synchronized
    fun detect(frame: Bitmap, confThresh: Float, iouThresh: Float): List<YoloDecoder.RawDet> {
        val lb = Preprocess.letterbox(frame, size, normalizeTo01 = true)
        outBuffers.values.forEach { it.rewind() }
        itp.runForMultipleInputsOutputs(arrayOf<Any>(lb.buffer), outBuffers.mapValues { it.value as Any })
        val tensors = outShapes.mapIndexed { i, shape ->
            val buf = outBuffers.getValue(i)
            buf.rewind()
            val arr = FloatArray(shape.fold(1) { a, b -> a * b })
            buf.asFloatBuffer().get(arr)
            RawTensor(arr, shape)
        }
        return YoloDecoder.decode(tensors, lb, confThresh, iouThresh, numClasses = 1)
    }

    companion object {
        /** On. Set false to turn stairs detection off without removing the model. Walk test on real stairs still pending. */
        const val ENABLED = true
        private const val ASSET = "models/stairs_det.tflite"
        private const val TAG = "SecondSense/stairs"

        /** Returns null when disabled, when the asset is missing, or when the model is not FP32. */
        fun tryCreate(context: Context): StairsDetector? {
            if (!ENABLED) return null
            return try {
                val model = context.assets.openFd(ASSET).use { fd ->
                    fd.createInputStream().channel.use { ch ->
                        ch.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                    }
                }
                val itp = Interpreter(model, Interpreter.Options().setNumThreads(2))
                val inTensor = itp.getInputTensor(0)
                require(inTensor.dataType() == DataType.FLOAT32) { "input is not FP32" }
                val outIdx = (0 until itp.outputTensorCount).toList()
                require(outIdx.all { itp.getOutputTensor(it).dataType() == DataType.FLOAT32 }) { "output is not FP32" }
                val shapes = outIdx.map { itp.getOutputTensor(it).shape() }
                val bufs = outIdx.associateWith { i ->
                    ByteBuffer.allocateDirect(itp.getOutputTensor(i).numBytes()).order(ByteOrder.nativeOrder())
                }
                Log.i(TAG, "ready: input ${inTensor.shape().toList()}, outputs ${shapes.map { it.toList() }}")
                StairsDetector(itp, inTensor.shape()[1], bufs, shapes)
            } catch (t: Throwable) {
                Log.w(TAG, "stairs detector disabled: ${t.message}")
                null
            }
        }
    }
}
