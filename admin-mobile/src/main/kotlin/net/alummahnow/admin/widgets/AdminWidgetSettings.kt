package net.alummahnow.admin.widgets

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.core.content.edit
import net.alummahnow.widgets.WidgetPrefs

/** What was chosen on this device: how often to update, and each placed widget's own period or preset. */
class AdminWidgetSettings(prefs: SharedPreferences) : WidgetPrefs(prefs) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    fun choice(widgetId: Int) = AdminWidgetChoice(
        AdminWidgetChoice.period(prefs.getInt("$DAYS$widgetId", 0)),
        AdminWidgetPreset.of(prefs.getString("$PRESET$widgetId", null))
    )

    fun choose(widgetId: Int, choice: AdminWidgetChoice) = prefs.edit {
        putInt("$DAYS$widgetId", choice.days)
        putString("$PRESET$widgetId", choice.preset.name)
    }

    fun forget(widgetIds: IntArray) = prefs.edit {
        widgetIds.forEach {
            remove("$DAYS$it")
            remove("$PRESET$it")
        }
    }

    /** The launcher was restored and numbers its widgets anew. */
    fun renumber(old: IntArray, new: IntArray) {
        val choices = old.map(::choice)
        forget(old)
        new.zip(choices).forEach { (id, choice) -> choose(id, choice) }
    }

    private companion object {
        const val PREFS = "admin_widgets"
        const val DAYS = "days_"
        const val PRESET = "preset_"
    }
}

private const val EXTRA_DAYS = "days"
private const val EXTRA_PRESET = "preset"

internal fun Intent.put(choice: AdminWidgetChoice): Intent = putExtra(EXTRA_DAYS, choice.days).putExtra(EXTRA_PRESET, choice.preset.name)

internal fun Intent.adminWidgetChoice() =
    AdminWidgetChoice(AdminWidgetChoice.period(getIntExtra(EXTRA_DAYS, 0)), AdminWidgetPreset.of(getStringExtra(EXTRA_PRESET)))
