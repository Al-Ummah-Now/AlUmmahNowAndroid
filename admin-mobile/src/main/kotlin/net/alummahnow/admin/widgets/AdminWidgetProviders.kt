package net.alummahnow.admin.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.work.WorkerParameters
import net.alummahnow.widgets.WidgetTimes
import net.alummahnow.widgets.WidgetWorker

/** Implemented by the application: the one [AdminWidgets] of its process, null in a build without widgets. */
interface AdminWidgetsHost {
    val adminWidgets: AdminWidgets?
}

val Context.adminWidgets: AdminWidgets? get() = (applicationContext as? AdminWidgetsHost)?.adminWidgets

/** A kind of widget in the system's picker. The system calls it; everything is done by [AdminWidgets]. */
abstract class AdminWidgetProvider(val kind: AdminWidgetKind) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = async(context) { it.placed(ids.toSet()) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        async(context) { it.draw(setOf(id)) }

    override fun onDeleted(context: Context, ids: IntArray) = async(context) { it.removed(ids) }

    override fun onRestored(context: Context, old: IntArray, new: IntArray) = async(context) {
        it.settings.renumber(old, new)
        it.placed(new.toSet())
    }
}

class OverviewWidget : AdminWidgetProvider(AdminWidgetKind.OVERVIEW)

class AttentionWidget : AdminWidgetProvider(AdminWidgetKind.ATTENTION)

class HealthWidget : AdminWidgetProvider(AdminWidgetKind.HEALTH)

class LiveWidget : AdminWidgetProvider(AdminWidgetKind.LIVE)

class JobsWidget : AdminWidgetProvider(AdminWidgetKind.JOBS)

class UsersWidget : AdminWidgetProvider(AdminWidgetKind.USERS)

class VisitsWidget : AdminWidgetProvider(AdminWidgetKind.VISITS)

class ViewsWidget : AdminWidgetProvider(AdminWidgetKind.VIEWS)

class PlaybackWidget : AdminWidgetProvider(AdminWidgetKind.PLAYBACK)

class ContentWidget : AdminWidgetProvider(AdminWidgetKind.CONTENT)

class CostsWidget : AdminWidgetProvider(AdminWidgetKind.COSTS)

class CloudWidget : AdminWidgetProvider(AdminWidgetKind.CLOUD)

class NewsletterWidget : AdminWidgetProvider(AdminWidgetKind.NEWSLETTER)

val AdminWidgetKind.provider: Class<out AdminWidgetProvider>
    get() = when (this) {
        AdminWidgetKind.OVERVIEW -> OverviewWidget::class.java
        AdminWidgetKind.ATTENTION -> AttentionWidget::class.java
        AdminWidgetKind.HEALTH -> HealthWidget::class.java
        AdminWidgetKind.LIVE -> LiveWidget::class.java
        AdminWidgetKind.JOBS -> JobsWidget::class.java
        AdminWidgetKind.USERS -> UsersWidget::class.java
        AdminWidgetKind.VISITS -> VisitsWidget::class.java
        AdminWidgetKind.VIEWS -> ViewsWidget::class.java
        AdminWidgetKind.PLAYBACK -> PlaybackWidget::class.java
        AdminWidgetKind.CONTENT -> ContentWidget::class.java
        AdminWidgetKind.COSTS -> CostsWidget::class.java
        AdminWidgetKind.CLOUD -> CloudWidget::class.java
        AdminWidgetKind.NEWSLETTER -> NewsletterWidget::class.java
    }

/** The refresh sign, a widget added from the app, and what changes every text: the language, the time zone, a new version. */
class AdminWidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_REFRESH -> async(context) { it.refreshNow() }
            ACTION_PINNED -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val choice = intent.adminWidgetChoice()
                if (id != AppWidgetManager.INVALID_APPWIDGET_ID) async(context) { it.choose(id, choice) }
            }
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> async(context) { it.draw() }
        }
    }

    internal companion object {
        const val ACTION_REFRESH = "net.alummahnow.admin.widgets.REFRESH"
        const val ACTION_PINNED = "net.alummahnow.admin.widgets.PINNED"
    }
}

/** The receiver's process is kept until [work] is done. */
private fun BroadcastReceiver.async(context: Context, work: suspend (AdminWidgets) -> Unit) {
    val widgets = context.adminWidgets ?: return
    val pending: BroadcastReceiver.PendingResult? = goAsync()
    widgets.launch(onDone = { pending?.finish() }) { work(widgets) }
}

/** Updates the Admin widgets. */
class AdminWidgetWorker(context: Context, params: WorkerParameters) : WidgetWorker(context, params) {
    override val widgets get() = applicationContext.adminWidgets
}

/** When the widgets update by themselves. */
val AdminWidgetSchedule = WidgetTimes("admin-widgets", AdminWidgetWorker::class.java)
