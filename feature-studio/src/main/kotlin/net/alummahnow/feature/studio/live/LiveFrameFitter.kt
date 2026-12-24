package net.alummahnow.feature.studio.live

import java.nio.ByteBuffer

/**
 * Turns, scales and letterboxes camera frames into the stream's size. It runs for every pixel of 30 frames a second, so
 * nothing is allocated per frame: where a pixel comes from is a column part plus a row part, worked out once per
 * geometry. Used on one thread.
 */
internal class LiveFrameFitter(private val width: Int, private val height: Int) {
    private data class Geometry(
        val width: Int,
        val height: Int,
        val rotation: Int,
        val yRowStride: Int,
        val uvRowStride: Int,
        val uvPixelStride: Int
    )

    /** One plane: `out[y * width + x] = source[columns[x] + rows[y]]` inside the picture, `fill` around it. */
    private class Plan(val width: Int, val height: Int, val left: Int, val top: Int, val columns: IntArray, val rows: IntArray) {
        private val isStraight = columns.indices.all { columns[it] == columns[0] + it }

        fun copy(source: ByteArray, out: ByteArray, fill: Byte) {
            if (columns.size < width || rows.size < height) out.fill(fill)
            for (row in rows.indices) {
                val target = (top + row) * width + left
                val start = rows[row]
                if (isStraight) {
                    System.arraycopy(source, start + columns[0], out, target, columns.size)
                } else {
                    for (column in columns.indices) out[target + column] = source[start + columns[column]]
                }
            }
        }
    }

    private var geometry: Geometry? = null
    private var luma: Plan? = null
    private var chroma: Plan? = null

    val y = ByteArray(width * height)
    val u = ByteArray(width * height / 4)
    val v = ByteArray(width * height / 4)

    fun fit(frame: LiveVideoFrame) {
        val rotation = ((frame.rotationDegrees % FULL_TURN) + FULL_TURN) % FULL_TURN
        val next = Geometry(frame.width, frame.height, rotation, frame.yRowStride, frame.uvRowStride, frame.uvPixelStride)
        if (next != geometry) {
            geometry = next
            luma = plan(next, isChroma = false)
            chroma = plan(next, isChroma = true)
        }
        luma?.copy(frame.y, y, BLACK)
        chroma?.copy(frame.u, u, NEUTRAL)
        chroma?.copy(frame.v, v, NEUTRAL)
    }

    private fun plan(source: Geometry, isChroma: Boolean): Plan {
        val isTurned = source.rotation == 90 || source.rotation == 270
        val turnedWidth = if (isTurned) source.height else source.width
        val turnedHeight = if (isTurned) source.width else source.height
        val scale = minOf(width.toDouble() / turnedWidth, height.toDouble() / turnedHeight)
        val fitWidth = ((turnedWidth * scale).toInt() and 1.inv()).coerceIn(2, width)
        val fitHeight = ((turnedHeight * scale).toInt() and 1.inv()).coerceIn(2, height)
        val part = if (isChroma) 2 else 1
        val rowStride = if (isChroma) source.uvRowStride else source.yRowStride
        val pixelStride = if (isChroma) source.uvPixelStride else 1
        val lastX = source.width / part - 1
        val lastY = source.height / part - 1
        // Positions in the turned picture, for each column and row of the one that is sent
        val across = IntArray(fitWidth / part) { it * (turnedWidth / part) / (fitWidth / part) }
        val down = IntArray(fitHeight / part) { it * (turnedHeight / part) / (fitHeight / part) }
        val (columns, rows) = when (source.rotation) {
            90 -> across.scaled { (lastY - it) * rowStride } to down.scaled { it * pixelStride }
            180 -> across.scaled { (lastX - it) * pixelStride } to down.scaled { (lastY - it) * rowStride }
            270 -> across.scaled { it * rowStride } to down.scaled { (lastX - it) * pixelStride }
            else -> across.scaled { it * pixelStride } to down.scaled { it * rowStride }
        }
        return Plan(
            width = width / part,
            height = height / part,
            left = (((width - fitWidth) / 2) and 1.inv()) / part,
            top = (((height - fitHeight) / 2) and 1.inv()) / part,
            columns = columns,
            rows = rows
        )
    }

    private inline fun IntArray.scaled(offset: (Int) -> Int): IntArray = IntArray(size) { offset(this[it]) }

    /** Writes a fitted plane into a codec's buffer, whatever its strides are. */
    fun write(plane: ByteArray, planeWidth: Int, target: ByteBuffer, rowStride: Int, pixelStride: Int, start: Int = 0) {
        for (row in 0 until plane.size / planeWidth) {
            val from = row * planeWidth
            val to = start + row * rowStride
            if (pixelStride == 1) {
                target.position(to)
                target.put(plane, from, planeWidth)
            } else {
                for (column in 0 until planeWidth) target.put(to + column * pixelStride, plane[from + column])
            }
        }
    }

    private companion object {
        const val FULL_TURN = 360
        const val BLACK: Byte = 16
        const val NEUTRAL: Byte = -128
    }
}

/**
 * A camera frame's time on the clock the microphone uses ([System.nanoTime]). Most cameras stamp frames with the time
 * since boot, which also counts the hours the device slept; [System.nanoTime] does not.
 */
internal fun cameraTimeOnAudioClock(frameNs: Long, nanoTime: Long, sinceBootNs: Long): Long =
    if (kotlin.math.abs(sinceBootNs - frameNs) < kotlin.math.abs(nanoTime - frameNs)) frameNs - (sinceBootNs - nanoTime) else frameNs
