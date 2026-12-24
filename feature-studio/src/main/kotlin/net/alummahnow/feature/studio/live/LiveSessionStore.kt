package net.alummahnow.feature.studio.live

import android.content.Context
import androidx.core.content.edit

/** A stream that was started on this device and is not known to have ended. Never holds the stream key. */
data class LiveRecord(val owner: LiveOwner, val streamId: String, val title: String, val startedAtMs: Long?)

/** Remembers the stream on air, so an app that was killed can still offer to end it. */
interface LiveSessionStore {
    fun load(): LiveRecord?
    fun save(record: LiveRecord)
    fun clear()
}

class SharedPrefsLiveSessionStore(context: Context) : LiveSessionStore {
    private val prefs = context.applicationContext.getSharedPreferences("aun_studio_live_session", Context.MODE_PRIVATE)

    override fun load(): LiveRecord? {
        val user = prefs.getString(USER, null) ?: return null
        val channel = prefs.getString(CHANNEL, null) ?: return null
        val stream = prefs.getString(STREAM, null) ?: return null
        val started = prefs.getLong(STARTED, 0).takeIf { it > 0 }
        return LiveRecord(LiveOwner(user, channel), stream, prefs.getString(TITLE, null).orEmpty(), started)
    }

    override fun save(record: LiveRecord) = prefs.edit {
        putString(USER, record.owner.userId)
        putString(CHANNEL, record.owner.channelId)
        putString(STREAM, record.streamId)
        putString(TITLE, record.title)
        putLong(STARTED, record.startedAtMs ?: 0)
    }

    override fun clear() = prefs.edit { clear() }

    private companion object {
        const val USER = "user"
        const val CHANNEL = "channel"
        const val STREAM = "stream"
        const val TITLE = "title"
        const val STARTED = "startedAt"
    }
}
