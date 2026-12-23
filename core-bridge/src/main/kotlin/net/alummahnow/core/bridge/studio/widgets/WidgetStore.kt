package net.alummahnow.core.bridge.studio.widgets

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import net.alummahnow.core.bridge.AunLog

/**
 * The widgets' saved numbers: one JSON file in the app's private, never backed-up storage ([dir]), read once and kept in
 * memory. Every change of account starts a new [ticket], and a write with an older one is dropped, so an answer that
 * arrives after a sign-out can never bring the numbers back.
 */
class WidgetStore(private val dir: File, private val salt: () -> String) {
    private val file = File(dir, "snapshot.json")
    private val mutable = MutableStateFlow(load())
    val snapshot: StateFlow<WidgetSnapshot> = mutable.asStateFlow()

    /** The account the snapshot is of, as a number that changes with every account and every sign-out. */
    @Volatile var ticket: Long = 0
        private set

    /** The mark of [userId]: tells two accounts apart without keeping either. */
    fun markOf(userId: String): String =
        MessageDigest.getInstance("SHA-256").digest("${salt()}:$userId".toByteArray()).joinToString("") { b ->
            "${HEX[b.toInt() shr NIBBLE and LOW]}${HEX[b.toInt() and LOW]}"
        }

    /** Changes the snapshot if [ticket] is still the one of now. */
    @Synchronized
    fun update(ticket: Long, change: (WidgetSnapshot) -> WidgetSnapshot): Boolean {
        if (ticket != this.ticket) return false
        val next = change(mutable.value)
        if (next == mutable.value) return true
        mutable.value = next
        save(next)
        return true
    }

    /** Forgets every number, name and title, in memory and on disk, and starts again with [session] and [owner]. */
    @Synchronized
    fun reset(session: WidgetSession, owner: String? = null, openChannelId: String? = null) {
        ticket++
        val next = WidgetSnapshot(session = session, owner = owner, openChannelId = openChannelId)
        mutable.value = next
        dir.listFiles()?.forEach { it.deleteRecursively() }
        save(next)
    }

    private fun load(): WidgetSnapshot = try {
        if (file.exists()) JSON.decodeFromString<WidgetSnapshot>(file.readText()).takeIf { it.version == WidgetSnapshot.VERSION } else null
    } catch (e: IOException) {
        unreadable(e)
    } catch (e: SerializationException) {
        unreadable(e)
    } catch (e: IllegalArgumentException) {
        unreadable(e)
    } ?: WidgetSnapshot()

    private fun unreadable(e: Exception): WidgetSnapshot? {
        AunLog.w("widgets", "snapshot unreadable", "type" to e.javaClass.simpleName)
        return null
    }

    private fun save(next: WidgetSnapshot) {
        try {
            dir.mkdirs()
            val fresh = File(dir, "snapshot.json.new")
            fresh.writeText(JSON.encodeToString(WidgetSnapshot.serializer(), next))
            if (!fresh.renameTo(file)) throw IOException("rename")
        } catch (e: IOException) {
            // The widgets still show what is in memory; the next start reads the numbers again.
            AunLog.w("widgets", "snapshot not saved", "type" to e.javaClass.simpleName)
        }
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
        const val HEX = "0123456789abcdef"
        const val NIBBLE = 4
        const val LOW = 0xF
    }
}
