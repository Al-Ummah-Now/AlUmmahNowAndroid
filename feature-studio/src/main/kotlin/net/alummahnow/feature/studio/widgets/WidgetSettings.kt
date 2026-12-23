package net.alummahnow.feature.studio.widgets

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.feature.studio.R

/** "Update widgets": one choice for all of them. [minutes] is the time between two background updates, null for none. */
enum class WidgetPace(@param:StringRes val label: Int, val minutes: Int?) {
    /** The system runs an app's work every 15 minutes at the most; while Studio is open the widgets follow it each minute. */
    LIVE(R.string.studio_widget_pace_live, 15),
    MINUTES_15(R.string.studio_widget_pace_15, 15),
    MINUTES_30(R.string.studio_widget_pace_30, 30),
    HOUR(R.string.studio_widget_pace_60, 60),
    HOURS_3(R.string.studio_widget_pace_180, 180),
    MANUAL(R.string.studio_widget_pace_manual, null);

    companion object {
        val DEFAULT = HOUR

        fun of(name: String?): WidgetPace = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * What was chosen on this device: how often to update, and each placed widget's own channel and period. No number, name or
 * token is kept here. A widget keeps its choice when the account changes: a channel the new account does not have says so.
 */
class WidgetSettings(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private val mutablePace = MutableStateFlow(WidgetPace.of(prefs.getString(PACE, null)))
    val pace: StateFlow<WidgetPace> = mutablePace.asStateFlow()

    fun setPace(pace: WidgetPace) {
        prefs.edit { putString(PACE, pace.name) }
        mutablePace.value = pace
    }

    fun choice(widgetId: Int): WidgetChoice =
        WidgetChoice(prefs.getString("$CHANNEL$widgetId", null), WidgetPeriod.ofDays(prefs.getInt("$PERIOD$widgetId", 0)))

    fun choose(widgetId: Int, choice: WidgetChoice) = prefs.edit {
        putString("$CHANNEL$widgetId", choice.channelId)
        putInt("$PERIOD$widgetId", choice.period.days)
    }

    fun forget(widgetIds: IntArray) = prefs.edit {
        widgetIds.forEach {
            remove("$CHANNEL$it")
            remove("$PERIOD$it")
        }
    }

    /** The launcher was restored and numbers its widgets anew. */
    fun renumber(old: IntArray, new: IntArray) {
        val choices = old.map(::choice)
        forget(old)
        new.zip(choices).forEach { (id, choice) -> choose(id, choice) }
    }

    /** Mixed into the account's mark, so the mark means nothing outside this device. */
    @Synchronized
    fun salt(): String = prefs.getString(SALT, null)
        ?: UUID.randomUUID().toString().also { prefs.edit(commit = true) { putString(SALT, it) } }

    /** What the picker's preview of a widget was last made for: the version, the language and the theme. */
    fun previewOf(kind: WidgetKind): String? = prefs.getString("$PREVIEW${kind.name}", null)

    fun setPreview(kind: WidgetKind, of: String) = prefs.edit { putString("$PREVIEW${kind.name}", of) }

    private companion object {
        const val PREFS = "studio_widgets"
        const val PACE = "pace"
        const val SALT = "salt"
        const val CHANNEL = "channel_"
        const val PERIOD = "period_"
        const val PREVIEW = "preview_"
    }
}
