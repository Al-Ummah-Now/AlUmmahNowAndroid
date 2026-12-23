package net.alummahnow.feature.studio.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle

/** A kind of widget in the system's picker. The system calls it; everything is done by [StudioWidgets]. */
abstract class StudioWidgetProvider(val kind: WidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async(context) { it.placed(ids.toSet()) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        async(context) { it.draw(setOf(id)) }

    override fun onDeleted(context: Context, ids: IntArray) = async(context) { it.removed(ids) }

    override fun onRestored(context: Context, old: IntArray, new: IntArray) = async(context) {
        it.settings.renumber(old, new)
        it.placed(new.toSet())
    }
}

class ChannelWidget : StudioWidgetProvider(WidgetKind.CHANNEL)

class ViewsWidget : StudioWidgetProvider(WidgetKind.VIEWS)

class SubscribersWidget : StudioWidgetProvider(WidgetKind.SUBSCRIBERS)

class WatchTimeWidget : StudioWidgetProvider(WidgetKind.WATCH_TIME)

class LatestVideoWidget : StudioWidgetProvider(WidgetKind.LATEST)

class TopVideosWidget : StudioWidgetProvider(WidgetKind.TOP)

class LiveWidget : StudioWidgetProvider(WidgetKind.LIVE)

class AudienceWidget : StudioWidgetProvider(WidgetKind.AUDIENCE)

val WidgetKind.provider: Class<out StudioWidgetProvider>
    get() = when (this) {
        WidgetKind.CHANNEL -> ChannelWidget::class.java
        WidgetKind.VIEWS -> ViewsWidget::class.java
        WidgetKind.SUBSCRIBERS -> SubscribersWidget::class.java
        WidgetKind.WATCH_TIME -> WatchTimeWidget::class.java
        WidgetKind.LATEST -> LatestVideoWidget::class.java
        WidgetKind.TOP -> TopVideosWidget::class.java
        WidgetKind.LIVE -> LiveWidget::class.java
        WidgetKind.AUDIENCE -> AudienceWidget::class.java
    }

/** The refresh sign, a widget added from the app, and what changes every text: the language, the time zone, a new version. */
class StudioWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> async(context) { it.refreshNow() }
            ACTION_PINNED -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val choice = intent.widgetChoice()
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) async(context) { it.choose(id, choice) }
            }
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> async(context) { it.draw() }
        }
    }

    internal companion object {
        const val ACTION_REFRESH = "net.alummahnow.feature.studio.widgets.REFRESH"
        const val ACTION_PINNED = "net.alummahnow.feature.studio.widgets.PINNED"
    }
}

/** The receiver's process is kept until [work] is done. */
private fun BroadcastReceiver.async(context: Context, work: suspend (StudioWidgets) -> Unit) {
    val widgets = context.studioWidgets ?: return
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    widgets.launch(onDone = { pending?.finish() }) { work(widgets) }
}
