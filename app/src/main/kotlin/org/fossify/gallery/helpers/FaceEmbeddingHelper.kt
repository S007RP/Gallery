package org.fossify.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

class FaceEmbeddingHelper(private val context: Context) {

    private var interpreter: Interpreter? = null

    private fun getInterpreter(): Interpreter? {
        if (interpreter == null) {
            try {
                val bytes = context.assets.open("mobile_face_net.tflite").use { it.readBytes() }
                val buffer = ByteBuffer.allocateDirect(bytes.size)
                    .order(ByteOrder.nativeOrder())
                    .put(bytes)
                buffer.rewind()
                interpreter = Interpreter(buffer)
            } catch (e: Exception) {
                interpreter = null
            }
        }
        return interpreter
    }

    fun getEmbeddingFromFace(fullBitmap: Bitmap, faceBox: Rect): FloatArray? {
        val interp = getInterpreter() ?: return null
        val left = faceBox.left.coerceAtLeast(0)
        val top = faceBox.top.coerceAtLeast(0)
        val right = faceBox.right.coerceAtMost(fullBitmap.width)
        val bottom = faceBox.bottom.coerceAtMost(fullBitmap.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null

        val cropped = Bitmap.createBitmap(fullBitmap, left, top, width, height)
        val scaled = Bitmap.createScaledBitmap(cropped, 112, 112, true)

        val inputBuffer = ByteBuffer.allocateDirect(112 * 112 * 3 * 4)
            .order(ByteOrder.nativeOrder())
        val pixels = IntArray(112 * 112)
        scaled.getPixels(pixels, 0, 112, 0, 0, 112, 112)

        for (pixel in pixels) {
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            inputBuffer.putFloat((r - 127.5f) / 128.0f)
            inputBuffer.putFloat((g - 127.5f) / 128.0f)
            inputBuffer.putFloat((b - 127.5f) / 128.0f)
        }
        inputBuffer.rewind()

        val outputShape = interp.getOutputTensor(0).shape()
        val outputSize = outputShape.last()
        val output = Array(1) { FloatArray(outputSize) }

        interp.run(inputBuffer, output)
        val raw = output[0]

        var norm = 0f
        for (v in raw) norm += v * v
        norm = sqrt(norm)
        return FloatArray(raw.size) { i -> if (norm > 0f) raw[i] / norm else raw[i] }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        return if (normA > 0f && normB > 0f) {
            dot / (sqrt(normA) * sqrt(normB))
        } else {
            0f
        }
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }
}
