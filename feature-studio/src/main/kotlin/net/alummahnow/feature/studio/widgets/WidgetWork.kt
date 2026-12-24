package net.alummahnow.feature.studio.widgets

import android.content.Context
import androidx.work.WorkerParameters
import net.alummahnow.widgets.WidgetTimes
import net.alummahnow.widgets.WidgetWorker

/** Updates Studio's widgets. */
class StudioWidgetWorker(context: Context, params: WorkerParameters) : WidgetWorker(context, params) {
    override val widgets get() = applicationContext.studioWidgets
}

/** When the widgets update by themselves. */
val WidgetSchedule = WidgetTimes("studio-widgets", StudioWidgetWorker::class.java)
