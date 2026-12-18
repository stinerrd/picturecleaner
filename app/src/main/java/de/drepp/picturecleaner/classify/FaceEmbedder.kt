package de.drepp.picturecleaner.classify

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import java.nio.FloatBuffer
import kotlin.math.sqrt

/**
 * Эмбеддинг лица (InceptionResnetV1, facenet-pytorch, ONNX). Вход — RGB
 * 160×160, нормировка (x-127.5)/128; выход нормируется до единичной длины,
 * чтобы скалярное произведение было косинусной близостью.
 *
 * Модель `face.onnx` лежит в assets. Входной тензор NCHW [1,3,160,160].
 * Сборка — `calibration/export_face.py`.
 */
class FaceEmbedder(context: Context) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String

    init {
        val model = context.assets.open("face.onnx").use { it.readBytes() }
        session = env.createSession(model, OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) })
        inputName = session.inputNames.first()
    }

    /** Эмбеддинг лица в рамке [box] кадра [bitmap]; null, если кроп пуст. */
    fun embed(bitmap: Bitmap, box: Rect): FloatArray? {
        val face = crop(bitmap, box) ?: return null
        val chw = toChw(face)
        if (face !== bitmap) face.recycle()
        val raw = OnnxTensor.createTensor(env, FloatBuffer.wrap(chw), longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                (result[0].value as Array<FloatArray>)[0]
            }
        }
        return normalize(raw)
    }

    private fun crop(bitmap: Bitmap, box: Rect): Bitmap? {
        val left = box.left.coerceIn(0, bitmap.width - 1)
        val top = box.top.coerceIn(0, bitmap.height - 1)
        val right = box.right.coerceIn(left + 1, bitmap.width)
        val bottom = box.bottom.coerceIn(top + 1, bitmap.height)
        val face = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        val scaled = Bitmap.createScaledBitmap(face, SIZE, SIZE, true)
        if (scaled !== face) face.recycle()
        return scaled
    }

    private fun toChw(bitmap: Bitmap): FloatArray {
        val pixels = IntArray(SIZE * SIZE)
        bitmap.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
        val plane = SIZE * SIZE
        val out = FloatArray(3 * plane)
        for (i in pixels.indices) {
            val p = pixels[i]
            out[i] = (((p shr 16) and 0xFF) - 127.5f) / 128f
            out[plane + i] = (((p shr 8) and 0xFF) - 127.5f) / 128f
            out[2 * plane + i] = ((p and 0xFF) - 127.5f) / 128f
        }
        return out
    }

    override fun close() = session.close()

    companion object {
        // InceptionResnetV1 (facenet-pytorch): вход 160×160, нормировка (x-127.5)/128.
        const val SIZE = 160

        fun normalize(v: FloatArray): FloatArray {
            val norm = sqrt(v.fold(0f) { acc, x -> acc + x * x }).coerceAtLeast(1e-6f)
            return FloatArray(v.size) { v[it] / norm }
        }
    }
}
