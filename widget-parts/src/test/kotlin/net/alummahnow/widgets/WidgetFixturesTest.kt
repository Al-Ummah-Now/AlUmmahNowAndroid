package net.alummahnow.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the apps' widget tests stand on: a widget service any thread may call, and work that ends with its test. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], shadows = [ThreadSafeAppWidgetManager::class])
class WidgetFixturesTest {
    class First : AppWidgetProvider()

    class Second : AppWidgetProvider()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** As in the apps: widgets are placed on one thread while the work of the ones before reads and draws them on others. */
    @Test
    fun `widgets are placed, listed and drawn from several threads at once`() {
        val manager = AppWidgetManager.getInstance(context)
        val providers = listOf(First::class.java, Second::class.java)
        val start = CyclicBarrier(providers.size * 2)
        val placing = AtomicInteger(providers.size)
        val threads = Executors.newFixedThreadPool(start.parties)
        fun ids(provider: Class<out AppWidgetProvider>) = manager.getAppWidgetIds(ComponentName(context, provider)).toList()
        val placed = providers.map { provider ->
            threads.submit(
                Callable {
                    start.await()
                    try {
                        List(EACH) { shadowOf(manager).createWidget(provider, R.layout.widget_starting) }
                    } finally {
                        placing.decrementAndGet()
                    }
                }
            )
        }
        val reading = providers.map { provider ->
            threads.submit(
                Callable {
                    start.await()
                    while (placing.get() > 0) {
                        ids(provider).lastOrNull()?.let { id ->
                            manager.getAppWidgetOptions(id)
                            manager.updateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_starting))
                        }
                    }
                }
            )
        }
        threads.shutdown()
        reading.forEach { it.get(AT_MOST_S, TimeUnit.SECONDS) }
        val made = placed.map { it.get(AT_MOST_S, TimeUnit.SECONDS) }
        assertEquals("each has an id of its own", EACH * providers.size, made.flatten().toSet().size)
        assertEquals(made.map { it.toSet() }, providers.map { ids(it).toSet() })
    }

    class SlowToStop(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(NonCancellable) {
            begun.countDown()
            delay(300)
            isOver = true
            Result.success()
        }
    }

    @Test
    fun `the work of a test is over when the test is`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(WidgetTestWork(scope)).build()
        )
        val work = OneTimeWorkRequest.Builder(SlowToStop::class.java).build()
        WorkManager.getInstance(context).enqueue(work)
        assertTrue(begun.await(AT_MOST_S, TimeUnit.SECONDS))
        scope.end()
        assertTrue(isOver)
    }

    private companion object {
        const val EACH = 300
        const val AT_MOST_S = 30L
        val begun = CountDownLatch(1)

        @Volatile var isOver = false
    }
}
