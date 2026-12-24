package net.alummahnow.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.os.BundleCompat
import net.alummahnow.core.bridge.AunLog

/** The launcher's side of an app's widgets: which are placed, in what sizes, and how one is drawn or offered. */
class WidgetHome(context: Context) {
    private val context = context.applicationContext
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(this.context)

    fun ids(provider: Class<out AppWidgetProvider>): List<Int> =
        manager?.getAppWidgetIds(ComponentName(context, provider))?.toList().orEmpty()

    /** The provider of the placed widget [id] if it is one of this app's: a settings page is open to any launcher. */
    fun providerOf(id: Int): String? =
        manager?.getAppWidgetInfo(id)?.provider?.takeIf { it.packageName == context.packageName }?.className

    /** Draws the widget [id] with [make] in every size the launcher shows it in. */
    fun draw(id: Int, cells: WidgetCells, make: (SizeF) -> RemoteViews) {
        val manager = manager ?: return
        try {
            manager.updateAppWidget(id, sized(sizes(manager.getAppWidgetOptions(id), cells), make))
        } catch (
            // One launcher's refusal (pictures too large for it) must not keep the other widgets from being drawn.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException
        ) {
            AunLog.w("widgets", "not drawn", "type" to e.javaClass.simpleName)
        }
    }

    /** The launcher picks the views for the size it shows: a phone turned on its side, a fold opened. */
    private fun sized(sizes: List<SizeF>, make: (SizeF) -> RemoteViews): RemoteViews = when {
        sizes.size == 1 -> make(sizes[0])
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> RemoteViews(sizes.associateWith(make))
        else -> RemoteViews(make(sizes[1]), make(sizes[0]))
    }

    /** The sizes in dp the launcher shows the widget in; before Android 12 the upright one, then the one on its side. */
    private fun sizes(options: Bundle, cells: WidgetCells): List<SizeF> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val given = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            if (!given.isNullOrEmpty()) return given.distinct().take(MOST_SIZES)
        }
        val narrow = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).toFloat()
        val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).toFloat()
        val low = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).toFloat()
        val high = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).toFloat()
        if (narrow <= 0 || high <= 0) return listOf(cells.usual)
        return listOf(SizeF(narrow, high), SizeF(maxOf(wide, narrow), if (low > 0) low else high)).distinct()
    }

    /** Whether the launcher lets an app offer it a widget. */
    val canAdd: Boolean get() = manager?.isRequestPinAppWidgetSupported == true

    /** Asks the launcher to add a widget; it asks the person, then sends [pinned] with the new widget's id. */
    fun add(provider: Class<out AppWidgetProvider>, code: Int, pinned: Intent, preview: RemoteViews): Boolean {
        // The system adds the new widget's id to it, which only a mutable intent can take; it names our receiver.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val done = PendingIntent.getBroadcast(context, code, pinned, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
        val extras = Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview) }
        return manager?.requestPinAppWidget(ComponentName(context, provider), extras, done) == true
    }

    /** The sample for a launcher's own dialogs, whose cells may be taller than usual: the system takes the one that fits. */
    fun preview(cells: WidgetCells, sample: (SizeF) -> RemoteViews): RemoteViews = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        RemoteViews(listOf(cells.usual, cells.taller).associateWith(sample))
    } else {
        sample(cells.usual)
    }

    /** False when the system, which takes a few an hour, refused it. */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun setPreview(provider: Class<out AppWidgetProvider>, preview: RemoteViews): Boolean = manager?.setWidgetPreview(
        ComponentName(context, provider),
        AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
        preview
    ) == true

    private companion object {
        /** A foldable has four: upright and on its side, closed and open. */
        const val MOST_SIZES = 4
    }
}
