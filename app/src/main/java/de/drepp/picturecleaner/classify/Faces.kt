package de.drepp.picturecleaner.classify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import de.drepp.picturecleaner.data.OwnerFace
import java.io.File

/** Результат проверки фото на «сольное селфи владельца». */
enum class FaceVerdict {
    /** Ровно одно лицо, и оно совпало с эталоном владельца. */
    OWNER_SOLO,

    /** Лиц нет, их больше одного, или единственное лицо — не владелец. */
    OTHER,

    /** Фото не декодируется. */
    UNREADABLE,
}

/**
 * Детекция + эмбеддинг лиц для зачисления владельца и отбора его сольных
 * селфи. Держит ML Kit-детектор и MobileFaceNet открытыми на пачку файлов.
 */
class Faces(context: Context) : AutoCloseable {
    private val detector = FaceDetector()
    private val embedder = FaceEmbedder(context)

    /** Эмбеддинги всех достаточно крупных лиц на фото (для зачисления). */
    suspend fun facesOf(file: File): List<FloatArray> {
        val bitmap = decode(file) ?: return emptyList()
        return try {
            detector.detect(bitmap).filter { big(it, bitmap) }.mapNotNull { embedder.embed(bitmap, it) }
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Сольное ли это селфи владельца. Ровно одно крупное лицо и его близость
     * к ближайшему эталону ≥ [threshold]. Эталоны берутся из `owner_faces`.
     */
    suspend fun verdict(file: File, owners: List<OwnerFace>, threshold: Float): FaceVerdict {
        if (owners.isEmpty()) return FaceVerdict.OTHER
        val bitmap = decode(file) ?: return FaceVerdict.UNREADABLE
        return try {
            val boxes = detector.detect(bitmap).filter { big(it, bitmap) }
            if (boxes.size != 1) return FaceVerdict.OTHER
            val face = embedder.embed(bitmap, boxes.first()) ?: return FaceVerdict.OTHER
            val best = owners.maxOf { FaceClustering.cosine(face, it.embedding.toFloats()) }
            if (best >= threshold) FaceVerdict.OWNER_SOLO else FaceVerdict.OTHER
        } finally {
            bitmap.recycle()
        }
    }

    private fun big(box: Rect, bitmap: Bitmap): Boolean =
        minOf(box.width(), box.height()) >= FaceDetector.MIN_FACE_FRACTION * minOf(bitmap.width, bitmap.height)

    /** Декод с даунсэмплом: лица детектятся и на уменьшенном кадре, памяти меньше. */
    private fun decode(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    override fun close() {
        detector.close()
        embedder.close()
    }

    companion object {
        /** Короткая сторона кадра при детекции (достаточно для рамок лиц). */
        private const val MAX_SIDE = 1024

        // Порог «это я» при отборе: близость к БЛИЖАЙШЕМУ из эталонов (их до 8).
        // «Я-я» медиана ~0.5, «я-чужой» p95 ~0.51 — зазора нет, поэтому порог
        // консервативный: лучше пропустить своё редкое селфи, чем занести чужое
        // групповое. 0.5 терял половину своих же; 0.4 по ближайшему из эталонов
        // ловит заметно больше, оставаясь выше случайного шума.
        const val DEFAULT_THRESHOLD = 0.4f

        /**
         * Есть ли модель лиц в assets. Если её не собрали (`export_face.py`),
         * селфи-функция недоступна, но приложение не падает.
         */
        fun available(context: Context): Boolean =
            runCatching { context.assets.open("face.onnx").close() }.isSuccess
    }
}
