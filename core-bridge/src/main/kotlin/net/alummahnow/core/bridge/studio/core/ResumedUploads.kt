package net.alummahnow.core.bridge.studio.core

import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadPhase

/** Which uploads just went on after a break: said until more is saved. */
internal class ResumedUploads {
    /** The saved bytes each upload went on from after a break, until more are saved. */
    private val goneOnFrom = mutableMapOf<String, Long>()
    private val before = mutableMapOf<String, Pair<UploadPhase, Long>>()

    fun hasResumed(userId: String, item: UploadItem): Boolean = synchronized(goneOnFrom) {
        val key = "$userId/${item.id}"
        val last = before.put(key, item.phase to item.sentBytes)
        if (item.phase != UploadPhase.UPLOADING || item.sentBytes <= 0) {
            goneOnFrom -= key
            return false
        }
        // Not seen before in this process: the app was closed in between.
        if (last == null || (last.first != UploadPhase.UPLOADING && last.second > 0)) goneOnFrom[key] = item.sentBytes
        if (goneOnFrom[key] != item.sentBytes) goneOnFrom -= key
        key in goneOnFrom
    }
}
