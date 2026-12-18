package de.drepp.picturecleaner.classify

/** Один кластер лиц: медоид (эталон), все эмбеддинги и пути-примеры. */
data class FaceCluster(
    val medoid: FloatArray,
    val members: List<FloatArray>,
    val samplePaths: List<String>,
) {
    val size: Int get() = members.size
}

/** Лицо, найденное при зачислении: эмбеддинг и путь исходного фото. */
data class DetectedFace(val embedding: FloatArray, val path: String)

object FaceClustering {
    /** Косинусная близость нормированных векторов (= скалярное произведение). */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        val n = minOf(a.size, b.size)
        for (i in 0 until n) dot += a[i] * b[i]
        return dot
    }

    /**
     * Жадная агломеративная кластеризация по косинусу: лицо идёт в первый
     * кластер, чей текущий медоид ближе порога, иначе заводит новый.
     * Медоид — элемент с максимальной суммой близостей к остальным
     * (устойчивее среднего к выбросам).
     */
    fun cluster(faces: List<DetectedFace>, threshold: Float = MERGE_THRESHOLD): List<FaceCluster> {
        val buckets = mutableListOf<MutableList<DetectedFace>>()
        for (face in faces) {
            val hit = buckets.firstOrNull { bucket -> cosine(bucket.first().embedding, face.embedding) >= threshold }
            if (hit != null) hit.add(face) else buckets.add(mutableListOf(face))
        }
        return buckets.map { bucket ->
            val embeddings = bucket.map { it.embedding }
            FaceCluster(
                medoid = medoid(embeddings),
                members = embeddings,
                samplePaths = bucket.map { it.path }.distinct().take(SAMPLES),
            )
        }.sortedByDescending { it.size }
    }

    private fun medoid(embeddings: List<FloatArray>): FloatArray {
        if (embeddings.size == 1) return embeddings[0]
        var best = embeddings[0]
        var bestSum = Float.NEGATIVE_INFINITY
        for (candidate in embeddings) {
            val sum = embeddings.sumOf { cosine(candidate, it).toDouble() }.toFloat()
            if (sum > bestSum) {
                bestSum = sum
                best = candidate
            }
        }
        return best
    }

    // Замер на 213 лицах камеры владельца (facenet/vggface2): «я-я» косинусы
    // размазаны (медиана 0.5, p5 0.26), поэтому порог низкий — иначе одно лицо
    // в разных ракурсах дробится на много кластеров. При 0.30 все 75 лиц
    // владельца держатся вместе, чужие отделены; при 0.35 теряется уже 15.
    const val MERGE_THRESHOLD = 0.30f
    const val SAMPLES = 4
}
