package de.drepp.picturecleaner.classify

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Детекция лиц на устройстве (ML Kit, оффлайн). Отдаёт рамки лиц крупнее
 * порога: мелкие лица в толпе за спиной не должны превращать групповое фото
 * в «сольное». Порог — доля от короткой стороны кадра.
 */
class FaceDetector : AutoCloseable {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
            .setMinFaceSize(MIN_FACE_FRACTION)
            .build(),
    )

    suspend fun detect(bitmap: Bitmap): List<Rect> {
        val image = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { cont ->
            detector.process(image)
                .addOnSuccessListener { faces -> cont.resume(faces.map { it.boundingBox }) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
    }

    override fun close() = detector.close()

    companion object {
        /** Лицо меньше этой доли короткой стороны кадра игнорируется. */
        const val MIN_FACE_FRACTION = 0.15f
    }
}
