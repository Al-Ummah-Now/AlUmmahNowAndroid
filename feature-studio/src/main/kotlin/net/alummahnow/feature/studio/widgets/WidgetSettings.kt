package net.alummahnow.feature.studio.widgets

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.widgets.WidgetPrefs

/**
 * What was chosen on this device: how often to update, and each placed widget's own channel and period. No number, name or
 * token is kept here. A widget keeps its choice when the account changes: a channel the new account does not have says so.
 */
class WidgetSettings(prefs: SharedPreferences) : WidgetPrefs(prefs) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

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

    private companion object {
        const val PREFS = "studio_widgets"
        const val CHANNEL = "channel_"
        const val PERIOD = "period_"
    }
}
