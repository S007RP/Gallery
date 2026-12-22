package org.fossify.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceLandmark
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan2
import kotlin.math.hypot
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

    fun getEmbeddingFromFace(fullBitmap: Bitmap, face: Face): FloatArray? {
        val aligned = alignFace(fullBitmap, face) ?: return null
        return runModel(aligned)
    }

    fun getEmbeddingFromFace(fullBitmap: Bitmap, faceBox: Rect): FloatArray? {
        val aligned = fallbackSquareCrop(fullBitmap, faceBox) ?: return null
        return runModel(aligned)
    }

    private fun alignFace(fullBitmap: Bitmap, face: Face): Bitmap? {
        val leftEyePos = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rightEyePos = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position

        if (leftEyePos != null && rightEyePos != null) {
            val eye1 = if (leftEyePos.x <= rightEyePos.x) leftEyePos else rightEyePos
            val eye2 = if (leftEyePos.x <= rightEyePos.x) rightEyePos else leftEyePos

            val dx = eye2.x - eye1.x
            val dy = eye2.y - eye1.y
            val dist = hypot(dx.toDouble(), dy.toDouble()).toFloat()

            if (dist > 10f) {
                val midX = (eye1.x + eye2.x) / 2f
                val midY = (eye1.y + eye2.y) / 2f
                val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()

                val targetDist = 35.2372f
                val scale = targetDist / dist

                val matrix = Matrix()
                matrix.postTranslate(-midX, -midY)
                matrix.postRotate(-angleDeg)
                matrix.postScale(scale, scale)
                matrix.postTranslate(55.9132f, 51.6963f)

                val output = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(output)
                canvas.drawColor(Color.BLACK)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                canvas.drawBitmap(fullBitmap, matrix, paint)
                return output
            }
        }

        return fallbackSquareCrop(fullBitmap, face.boundingBox)
    }

    private fun fallbackSquareCrop(fullBitmap: Bitmap, box: Rect): Bitmap? {
        val left = box.left.coerceAtLeast(0)
        val top = box.top.coerceAtLeast(0)
        val right = box.right.coerceAtMost(fullBitmap.width)
        val bottom = box.bottom.coerceAtMost(fullBitmap.height)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null

        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val side = maxOf(width, height).toFloat() * 1.35f
        val cropLeft = cx - side / 2f
        val cropTop = cy - side / 2f

        val matrix = Matrix()
        matrix.postTranslate(-cropLeft, -cropTop)
        matrix.postScale(112f / side, 112f / side)

        val output = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        canvas.drawBitmap(fullBitmap, matrix, paint)
        return output
    }

    private fun runModel(scaled: Bitmap): FloatArray? {
        val interp = getInterpreter() ?: return null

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
