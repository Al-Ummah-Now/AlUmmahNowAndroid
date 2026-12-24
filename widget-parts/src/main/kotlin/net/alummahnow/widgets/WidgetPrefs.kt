package net.alummahnow.widgets

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** "Update widgets": one choice for all of an app's. [minutes] is the time between two background updates, null for none. */
enum class WidgetPace(@param:StringRes val label: Int, val minutes: Int?) {
    /** The system runs an app's work every 15 minutes at the most; while the app is open the widgets follow it each minute. */
    LIVE(R.string.widget_pace_live, 15),
    MINUTES_15(R.string.widget_pace_15, 15),
    MINUTES_30(R.string.widget_pace_30, 30),
    HOUR(R.string.widget_pace_60, 60),
    HOURS_3(R.string.widget_pace_180, 180),
    MANUAL(R.string.widget_pace_manual, null);

    /** The number in "Every 15 minutes" and "Every 3 hours". */
    val said: Int get() = minutes.let { if (it == null || it < MINUTES_IN_HOUR) it ?: 0 else it / MINUTES_IN_HOUR }

    companion object {
        val DEFAULT = HOUR
        private const val MINUTES_IN_HOUR = 60

        fun of(name: String?): WidgetPace = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** What an app keeps about its widgets on this device, whichever they are. No number, name or token is kept here. */
open class WidgetPrefs(protected val prefs: SharedPreferences) {
    private val mutablePace = MutableStateFlow(WidgetPace.of(prefs.getString(PACE, null)))
    val pace: StateFlow<WidgetPace> = mutablePace.asStateFlow()

    fun setPace(pace: WidgetPace) {
        prefs.edit { putString(PACE, pace.name) }
        mutablePace.value = pace
    }

    /** Mixed into the account's mark, so the mark means nothing outside this device. */
    @Synchronized
    fun salt(): String = prefs.getString(SALT, null)
        ?: UUID.randomUUID().toString().also { prefs.edit(commit = true) { putString(SALT, it) } }

    /** What the picker's preview of a widget was last made for: the version, the language and the theme. */
    fun previewOf(kind: Enum<*>): String? = prefs.getString("$PREVIEW${kind.name}", null)

    fun setPreview(kind: Enum<*>, of: String) = prefs.edit { putString("$PREVIEW${kind.name}", of) }

    private companion object {
        const val PACE = "pace"
        const val SALT = "salt"
        const val PREVIEW = "preview_"
    }
}
