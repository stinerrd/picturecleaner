package de.drepp.picturecleaner.classify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

class FaceClusteringTest {
    private val random = Random(7)

    private fun unit(v: FloatArray): FloatArray {
        val n = sqrt(v.fold(0f) { a, x -> a + x * x }).coerceAtLeast(1e-6f)
        return FloatArray(v.size) { v[it] / n }
    }

    private fun near(center: FloatArray, jitter: Float): FloatArray =
        unit(FloatArray(center.size) { center[it] + (random.nextFloat() - 0.5f) * jitter })

    @Test
    fun cosineOfUnitVectorsIsOne() {
        val v = unit(floatArrayOf(1f, 2f, 3f, 4f))
        assertEquals(1f, FaceClustering.cosine(v, v), 1e-5f)
    }

    @Test
    fun groupsTwoPeopleAndRanksBySize() {
        val me = unit(FloatArray(32) { if (it < 16) 1f else 0f })
        val other = unit(FloatArray(32) { if (it < 16) 0f else 1f })
        val faces = List(20) { DetectedFace(near(me, 0.3f), "me$it.jpg") } +
            List(5) { DetectedFace(near(other, 0.3f), "other$it.jpg") }

        val clusters = FaceClustering.cluster(faces.shuffled(random))

        assertEquals(2, clusters.size)
        // Самый частый кластер — первый и это «я».
        assertTrue(clusters[0].size >= clusters[1].size)
        assertTrue(FaceClustering.cosine(clusters[0].medoid, me) > 0.9f)
        assertTrue(clusters[0].samplePaths.size <= FaceClustering.SAMPLES)
    }

    @Test
    fun medoidOfSingletonIsItself() {
        val v = unit(floatArrayOf(0.2f, -0.5f, 0.8f))
        val clusters = FaceClustering.cluster(listOf(DetectedFace(v, "a.jpg")))
        assertEquals(1, clusters.size)
        assertEquals(1f, FaceClustering.cosine(clusters[0].medoid, v), 1e-5f)
    }
}
