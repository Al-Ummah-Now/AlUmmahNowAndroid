package net.alummahnow.feature.studio.live

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** A frame whose every sample says where it is; rows are padded and chroma is interleaved, as cameras give it. */
internal fun testFrame(width: Int, height: Int, rotation: Int): LiveVideoFrame {
    val yStride = width + 3
    val uvStride = width + 4
    val y = ByteArray(yStride * height) { -1 }
    val u = ByteArray(uvStride * height / 2) { -1 }
    val v = ByteArray(uvStride * height / 2) { -1 }
    for (row in 0 until height) for (column in 0 until width) y[row * yStride + column] = (row * width + column).toByte()
    for (row in 0 until height / 2) {
        for (column in 0 until width / 2) {
            u[row * uvStride + column * 2] = (row * 10 + column).toByte()
            v[row * uvStride + column * 2] = (row * 10 + column + 100).toByte()
        }
    }
    return LiveVideoFrame(width, height, rotation, 0L, y, u, v, yStride, uvStride, 2)
}

class LiveFrameFitterTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun `a frame of the right size is copied as it is`() {
        val fitter = LiveFrameFitter(4, 2).apply { fit(testFrame(4, 2, 0)) }
        assertArrayEquals(bytes(0, 1, 2, 3, 4, 5, 6, 7), fitter.y)
        assertArrayEquals(bytes(0, 1), fitter.u)
        assertArrayEquals(bytes(100, 101), fitter.v)
    }

    @Test
    fun `turns follow the clock and the geometry can change between frames`() {
        val upright = LiveFrameFitter(2, 4)
        upright.fit(testFrame(4, 2, 90))
        assertArrayEquals(bytes(4, 0, 5, 1, 6, 2, 7, 3), upright.y)
        assertArrayEquals(bytes(0, 1), upright.u)
        upright.fit(testFrame(4, 2, 270))
        assertArrayEquals(bytes(3, 7, 2, 6, 1, 5, 0, 4), upright.y)
        assertArrayEquals(bytes(101, 100), upright.v)
        val wide = LiveFrameFitter(4, 2).apply { fit(testFrame(4, 2, 180)) }
        assertArrayEquals(bytes(7, 6, 5, 4, 3, 2, 1, 0), wide.y)
    }

    @Test
    fun `another shape is fitted between black bars, which are cleared for every frame`() {
        val fitter = LiveFrameFitter(8, 2)
        repeat(2) {
            fitter.fit(testFrame(4, 2, 0))
            assertArrayEquals(bytes(16, 16, 0, 1, 2, 3, 16, 16, 16, 16, 4, 5, 6, 7, 16, 16), fitter.y)
            assertArrayEquals(bytes(128, 0, 1, 128), fitter.u)
        }
    }

    @Test
    fun `planes go into padded and interleaved codec buffers`() {
        val fitter = LiveFrameFitter(4, 2).apply { fit(testFrame(4, 2, 0)) }
        val luma = ByteBuffer.allocateDirect(12)
        fitter.write(fitter.y, 4, luma, rowStride = 6, pixelStride = 1)
        assertEquals(listOf(0, 1, 2, 3, 0, 0, 4, 5, 6, 7, 0, 0), List(12) { luma.get(it).toInt() })
        val chroma = ByteBuffer.allocateDirect(4)
        fitter.write(fitter.u, 2, chroma, 4, 2)
        fitter.write(fitter.v, 2, chroma, 4, 2, start = 1)
        assertEquals(listOf(0, 100, 1, 101), List(4) { chroma.get(it).toInt() })
    }

    @Test
    fun `a camera that counts the hours asleep lands on the microphone's clock`() {
        val now = 5_000_000_000L
        val asleep = 7_200_000_000_000L
        assertEquals(now - 40, cameraTimeOnAudioClock(now + asleep - 40, nanoTime = now, sinceBootNs = now + asleep))
        assertEquals(now - 40, cameraTimeOnAudioClock(now - 40, nanoTime = now, sinceBootNs = now + asleep))
        assertEquals(now - 40, cameraTimeOnAudioClock(now - 40, nanoTime = now, sinceBootNs = now))
    }
}
