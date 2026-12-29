package net.alummahnow.core.bridge.studio.core

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.SpaceShortfall

/** Copies picked files into the staging [folder]. */
internal class PickedFileCopy(
    private val app: Context,
    private val folder: File,
    private val freeBytes: (File) -> Long,
    private val openTarget: (File) -> OutputStream
) {
    /**
     * Copies [source] to [target] when it fits with [StagingSpace.MARGIN_BYTES] to spare: space may have gone since
     * it was queued (other apps, other uploads). Throws [CoreError.NotEnoughSpace] when it doesn't fit, or when the
     * disk fills during the copy; then what was copied is deleted and the message says what is free after that.
     */
    suspend fun copy(source: String, sizeBytes: Long, target: File) {
        val size = sizeBytes.takeIf { it > 0 } ?: sourceSize(source)
        val shortfall = StagingSpace.shortfall(size, freeBytes(folder)) ?: try {
            copySource(source, target)
            null
        } catch (e: java.io.IOException) {
            if (!StagingSpace.isOutOfSpace(e)) throw e
            target.delete()
            SpaceShortfall(size + StagingSpace.MARGIN_BYTES, freeBytes(folder))
        }
        shortfall?.let { throw CoreError.NotEnoughSpace(it, 1) }
    }

    /** The picked file's size, 0 when it can't be read. */
    private fun sourceSize(path: String): Long = runCatching {
        val uri = Uri.parse(path)
        if (uri.scheme == "content") app.describeDocument(uri).second else File(uri.path ?: path).length()
    }.getOrDefault(0L)

    private suspend fun copySource(path: String, target: File) {
        val uri = Uri.parse(path)
        val source = readable {
            if (uri.scheme == "content") {
                requireNotNull(app.contentResolver.openInputStream(uri)) { "cannot open the picked file" }
            } else {
                File(uri.path ?: path).inputStream()
            }
        }
        source.use { input ->
            openTarget(target).use { output ->
                val buffer = ByteArray(COPY_BUFFER)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = readable { input.read(buffer) }
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    /** Reads from the picked file: whatever stops that (deleted, moved, access withdrawn) is [SourceGone]. */
    private inline fun <T> readable(read: () -> T): T = try {
        read()
    } catch (e: java.io.IOException) {
        throw SourceGone(e)
    } catch (e: SecurityException) {
        throw SourceGone(e)
    } catch (e: IllegalArgumentException) {
        throw SourceGone(e)
    } catch (e: IllegalStateException) {
        throw SourceGone(e)
    }

    private companion object {
        const val COPY_BUFFER = 1 shl 20
    }
}

/** The picked file can't be read any more. */
internal class SourceGone(cause: Throwable) : Exception("the picked file can't be read", cause)
