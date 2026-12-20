package net.alummahnow.core.bridge.studio.core

import android.system.ErrnoException
import android.system.OsConstants
import java.io.File
import net.alummahnow.core.bridge.studio.SpaceShortfall

/** The free-space check before a picked video is copied into app storage for upload. */
object StagingSpace {
    /** Room left for the system and the rest of the app after the copy: a full phone stops working well. */
    const val MARGIN_BYTES = 500_000_000L

    /** Null when [sizeBytes] fit in [freeBytes] with [MARGIN_BYTES] to spare. */
    fun shortfall(sizeBytes: Long, freeBytes: Long): SpaceShortfall? {
        val needed = sizeBytes.coerceAtLeast(0) + MARGIN_BYTES
        return if (freeBytes < needed) SpaceShortfall(needed, freeBytes.coerceAtLeast(0)) else null
    }

    /** Free bytes on [dir]'s volume that this app can write to. */
    fun freeBytes(dir: File): Long = dir.usableSpace

    /** True when [error], or a cause of it, says the disk is full (`ENOSPC`, or a quota: `EDQUOT`). */
    fun isOutOfSpace(error: Throwable?): Boolean = generateSequence(error) { it.cause.takeIf { cause -> cause !== it } }
        .take(MAX_CAUSES)
        .any {
            (it is ErrnoException && (it.errno == OsConstants.ENOSPC || it.errno == OsConstants.EDQUOT)) ||
                it.message?.let { m -> "ENOSPC" in m || "EDQUOT" in m || "No space left" in m } == true
        }

    private const val MAX_CAUSES = 8
}
