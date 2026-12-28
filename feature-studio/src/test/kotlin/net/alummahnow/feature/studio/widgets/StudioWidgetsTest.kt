package net.alummahnow.feature.studio.widgets

import android.app.Activity
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Bitmap
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AnalyticsWindow
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.widgets.ChannelDays
import net.alummahnow.core.bridge.studio.widgets.WidgetAudience
import net.alummahnow.core.bridge.studio.widgets.WidgetChannel
import net.alummahnow.core.bridge.studio.widgets.WidgetDay
import net.alummahnow.core.bridge.studio.widgets.WidgetLatest
import net.alummahnow.core.bridge.studio.widgets.WidgetLive
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSource
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.feature.studio.R
import net.alummahnow.widgets.R as WidgetR
import net.alummahnow.widgets.ThreadSafeAppWidgetManager
import net.alummahnow.widgets.WidgetPace
import net.alummahnow.widgets.WidgetTestWork
import net.alummahnow.widgets.WidgetTimes
import net.alummahnow.widgets.end
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The whole way from the session to what the launcher holds, with the system's widget and work services faked. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = StudioWidgetsTest.App::class, shadows = [ThreadSafeAppWidgetManager::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioWidgetsTest {
    class App :
        Application(),
        StudioWidgetsHost {
        var held: StudioWidgets? = null
        override val studioWidgets get() = held!!
    }

    private val app = ApplicationProvider.getApplicationContext<App>()
    private val manager = shadowOf(AppWidgetManager.getInstance(app))
    private val folder = File(app.noBackupFilesDir, "studio-widgets")
    private val session = MutableStateFlow<StudioAccount?>(account("u1", MINE))
    private val sources = mapOf("u1" to Server(MINE to 11, OTHER to 22), "u2" to Server(THEIRS to 33))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var clock = WidgetFixture.NOW.toEpochMilli()

    private fun account(id: String, channel: String?, reauth: Boolean = false) =
        StudioAccount(id, "Person $id", "$id@example.org", null, channel, needsReauth = reauth)

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(
            app,
            Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(WidgetTestWork(scope)).build()
        )
        app.held = create()
    }

    @After
    fun tearDown() = scope.end()

    private fun create() = StudioWidgets(
        app,
        StudioWidgetsApp(session, { sources.getValue(it) }, null, DisplayPrefsStore(app), "studio.example.org", "1", Activity::class.java),
        scope,
        now = { clock },
        fetch = { createBitmap(4, 4, Bitmap.Config.ARGB_8888) }
    )

    private val widgets get() = app.studioWidgets

    private fun place(kind: WidgetKind, choice: WidgetChoice = WidgetChoice()): Int =
        manager.createWidget(kind.provider, WidgetR.layout.widget_starting).also { widgets.settings.choose(it, choice) }

    private fun said(id: Int, @IdRes view: Int): String? =
        manager.getViewFor(id).findViewById<TextView>(view)?.takeIf { it.isShown || it.visibility == TextView.VISIBLE }?.text?.toString()

    private fun number(id: Int) = said(id, WidgetR.id.widget_number)

    /** For what is drawn by the app's own work: a view that is being replaced has no text for a moment. */
    private fun eventually(what: String, check: () -> Boolean) = runBlocking {
        val seen = withTimeoutOrNull(10_000) {
            while (!runCatching(check).getOrDefault(false)) delay(20)
            true
        }
        assertEquals(what, true, seen)
    }

    /**
     * Waits for what placing a widget began by itself: it is drawn, and a work of its own reads its numbers. Late, that work
     * would read in the middle of the test: before the start draws, so a test waiting for "signed out" takes the old text for
     * the new one; or at the later hour and with the failure a test has set, so the app is already waiting to try again and
     * the test's own work has nothing to do.
     */
    private suspend fun placingIsOver() {
        scope.coroutineContext.job.children.forEach { it.join() }
        val work = WorkManager.getInstance(app)
        while (work.getWorkInfosForUniqueWork(WidgetSchedule.now).get().any { !it.state.isFinished }) delay(20)
    }

    @Test
    fun `each widget shows its own channel and one request serves those that share it`() = runBlocking {
        val open = place(WidgetKind.VIEWS)
        val same = place(WidgetKind.SUBSCRIBERS, WidgetChoice(MINE))
        val other = place(WidgetKind.VIEWS, WidgetChoice(OTHER, WidgetPeriod.DAYS_7))
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals("28 days of 11", "308", number(open))
        assertEquals("7 days of 22", "154", number(other))
        assertEquals("Channel $OTHER", said(other, WidgetR.id.widget_owner))
        assertNotNull(number(same))
        assertEquals(listOf("channels", "days $MINE", "days $OTHER"), sources.getValue("u1").asked)
    }

    @Test
    fun `another account takes the numbers, names and pictures of the one before away at once`() = runBlocking {
        widgets.start()
        val id = place(WidgetKind.TOP)
        widgets.refresh(WidgetRound.BACKGROUND)
        assertTrue(folder.resolve("pictures").list()!!.isNotEmpty())
        val theirs = sources.getValue("u2")
        theirs.gate = CompletableDeferred()
        session.value = account("u2", THEIRS)
        eventually("empty until the new account's numbers are here") { said(id, WidgetR.id.widget_clip_title) == null }
        val saved = folder.walk().filter { it.isFile }.toList()
        assertEquals(listOf("snapshot.json"), saved.map { it.name })
        assertFalse(MINE in saved.single().readText())
        assertFalse("no account is named", "u2" in saved.single().readText())
        theirs.gate!!.complete(Unit)
        eventually("the new account's own video") { said(id, WidgetR.id.widget_clip_title) == "Video of $THEIRS" }
    }

    @Test
    fun `an update that is the first to see another account clears the widgets before it asks`() = runBlocking {
        val id = place(WidgetKind.TOP)
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals("Video of $MINE", said(id, WidgetR.id.widget_clip_title))
        val theirs = sources.getValue("u2")
        theirs.gate = CompletableDeferred()
        session.value = account("u2", THEIRS)
        val reading = async(Dispatchers.Default) { widgets.refresh(WidgetRound.BACKGROUND) }
        eventually("asked") { theirs.asked.isNotEmpty() }
        assertNull("nothing of the account before", said(id, WidgetR.id.widget_clip_title))
        theirs.gate!!.complete(Unit)
        reading.await()
        assertEquals("Video of $THEIRS", said(id, WidgetR.id.widget_clip_title))
    }

    @Test
    fun `an answer that comes after signing out is dropped`() = runBlocking {
        val mine = sources.getValue("u1")
        val id = place(WidgetKind.VIEWS)
        placingIsOver()
        widgets.start()
        eventually("signed in") { said(id, WidgetR.id.widget_message_title) != app.getString(R.string.studio_widget_signed_out_title) }
        mine.gate = CompletableDeferred()
        val reading = async(Dispatchers.Default) { widgets.refresh(WidgetRound.MANUAL) }
        eventually("on its way") { mine.asked.isNotEmpty() }
        session.value = null
        eventually("signed out") { said(id, WidgetR.id.widget_message_title) == app.getString(R.string.studio_widget_signed_out_title) }
        mine.gate!!.complete(Unit)
        reading.await()
        assertEquals(WidgetSession.SIGNED_OUT, widgets.snapshot.value.session)
        assertNull(widgets.snapshot.value.channels)
        assertTrue(widgets.snapshot.value.byChannel.isEmpty())
        eventually("still signed out") {
            said(id, WidgetR.id.widget_message_title) == app.getString(R.string.studio_widget_signed_out_title)
        }
    }

    @Test
    fun `signing out clears the widgets at once even while the first read is still on its way`() = runBlocking {
        val mine = sources.getValue("u1")
        mine.gate = CompletableDeferred()
        val id = place(WidgetKind.VIEWS)
        placingIsOver()
        widgets.start()
        eventually("on its way") { mine.asked.isNotEmpty() }
        session.value = null
        eventually("signed out") { said(id, WidgetR.id.widget_message_title) == app.getString(R.string.studio_widget_signed_out_title) }
        mine.gate!!.complete(Unit)
        assertEquals(WidgetSession.SIGNED_OUT, widgets.snapshot.value.session)
    }

    @Test
    fun `numbers of an account that signed out while the app was not running are gone at the next start`() = runBlocking {
        val id = place(WidgetKind.VIEWS)
        widgets.refresh(WidgetRound.BACKGROUND)
        assertTrue(MINE in folder.resolve("snapshot.json").readText())
        placingIsOver()
        session.value = null
        app.held = create()
        widgets.start()
        assertFalse("before anything is drawn", MINE in folder.resolve("snapshot.json").readText())
        eventually("drawn") { said(id, WidgetR.id.widget_message_title) == app.getString(R.string.studio_widget_signed_out_title) }
    }

    @Test
    fun `an expired sign-in says so and is not used`() = runBlocking {
        val id = place(WidgetKind.VIEWS)
        session.value = account("u1", MINE, reauth = true)
        widgets.refresh(WidgetRound.MANUAL)
        assertEquals(app.getString(R.string.studio_widget_expired_title), said(id, WidgetR.id.widget_message_title))
        assertTrue(sources.getValue("u1").asked.isEmpty())
    }

    @Test
    fun `one channel failing does not touch the widget of the other`() = runBlocking {
        val open = place(WidgetKind.VIEWS)
        val other = place(WidgetKind.VIEWS, WidgetChoice(OTHER))
        sources.getValue("u1").failing += OTHER
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals("308", number(open))
        assertEquals(app.getString(WidgetR.string.widget_failed_title), said(other, WidgetR.id.widget_message_title))
    }

    @Test
    fun `a widget of a channel the account does not have offers to choose another`() = runBlocking {
        val id = place(WidgetKind.VIEWS, WidgetChoice("gone"))
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals(app.getString(R.string.studio_widget_gone_title), said(id, WidgetR.id.widget_message_title))
        widgets.choose(id, WidgetChoice(OTHER))
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals("616", number(id))
    }

    @Test
    fun `tapping refresh says so at once and two taps are one reading`() = runBlocking {
        val id = place(WidgetKind.VIEWS)
        widgets.refresh(WidgetRound.BACKGROUND)
        val mine = sources.getValue("u1")
        mine.asked.clear()
        widgets.refreshNow()
        assertTrue("Updating…", app.getString(WidgetR.string.widget_updating) in listOf(said(id, WidgetR.id.widget_stamp)))
        val at = clock
        clock += 500
        widgets.refresh(WidgetRound.MANUAL, askedAt = at)
        widgets.refresh(WidgetRound.MANUAL, askedAt = at + 200)
        assertEquals(1, mine.asked.count { it == "days $MINE" })
        assertFalse(said(id, WidgetR.id.widget_stamp) == app.getString(WidgetR.string.widget_updating))
    }

    @Test
    fun `the work follows the choice and stops without widgets`() {
        fun regular() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(WidgetSchedule.regular).get()
            .firstOrNull { it.state == WorkInfo.State.ENQUEUED }
        WidgetSchedule.plan(app, WidgetPace.DEFAULT, placed = true, changed = false)
        assertEquals(TimeUnit.HOURS.toMillis(1), regular()?.periodicityInfo?.repeatIntervalMillis)
        assertEquals(NetworkType.CONNECTED, regular()?.constraints?.requiredNetworkType)
        assertEquals(true, regular()?.constraints?.requiresBatteryNotLow())
        WidgetSchedule.plan(app, WidgetPace.LIVE, placed = true, changed = true)
        assertEquals("the most often the system runs work", TimeUnit.MINUTES.toMillis(15), regular()?.periodicityInfo?.repeatIntervalMillis)
        WidgetSchedule.plan(app, WidgetPace.MANUAL, placed = true, changed = true)
        assertNull(regular())
        WidgetSchedule.plan(app, WidgetPace.HOURS_3, placed = true, changed = true)
        assertNotNull(regular())
        WidgetSchedule.plan(app, WidgetPace.HOURS_3, placed = false, changed = false)
        assertNull(regular())
    }

    @Test
    fun `the work reads for the widgets and tries again when it could not`() = runBlocking {
        val id = place(WidgetKind.VIEWS)
        placingIsOver()
        fun worker(attempt: Int, askedAt: Long = 0) = TestListenableWorkerBuilder<StudioWidgetWorker>(app)
            .setInputData(workDataOf(WidgetTimes.ASKED_AT to askedAt)).setRunAttemptCount(attempt).build()
        assertEquals(ListenableWorker.Result.success(), worker(0).doWork())
        assertEquals("308", number(id))
        sources.getValue("u1").failing += MINE
        clock += TimeUnit.HOURS.toMillis(1)
        assertEquals(ListenableWorker.Result.retry(), worker(0).doWork())
        clock += TimeUnit.HOURS.toMillis(1)
        assertEquals("then the next regular time", ListenableWorker.Result.success(), worker(3).doWork())
        assertEquals("a person sees the answer on the widget", ListenableWorker.Result.success(), worker(0, clock).doWork())
        assertEquals("the old numbers stay", "308", number(id))
    }

    @Test
    fun `the choices are kept by the app and go with their widget`() = runBlocking {
        val id = place(WidgetKind.VIEWS, WidgetChoice(OTHER, WidgetPeriod.DAYS_90))
        widgets.settings.setPace(WidgetPace.MINUTES_30)
        val again = WidgetSettings(app)
        assertEquals(WidgetPace.MINUTES_30, again.pace.value)
        assertEquals(WidgetChoice(OTHER, WidgetPeriod.DAYS_90), again.choice(id))
        widgets.settings.renumber(intArrayOf(id), intArrayOf(900))
        assertEquals(WidgetChoice(OTHER, WidgetPeriod.DAYS_90), widgets.settings.choice(900))
        assertEquals(WidgetChoice(), widgets.settings.choice(id))
        widgets.removed(intArrayOf(900))
        assertEquals(WidgetChoice(), widgets.settings.choice(900))
        assertEquals("a new device starts with an hour", WidgetPace.HOUR, WidgetPace.DEFAULT)
    }

    @Test
    fun `a widget added from the app gets the channel and period of its page`() {
        val id = place(WidgetKind.VIEWS)
        val pinned = Intent(app, StudioWidgetReceiver::class.java).setAction(StudioWidgetReceiver.ACTION_PINNED)
            .put(WidgetChoice(OTHER, WidgetPeriod.DAYS_7)).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        StudioWidgetReceiver().onReceive(app, pinned)
        eventually("chosen") { widgets.settings.choice(id) == WidgetChoice(OTHER, WidgetPeriod.DAYS_7) }
    }

    /** Every day of a channel has the same number of views, its own. */
    private class Server(vararg channels: Pair<String, Int>) : WidgetSource {
        private val views = channels.toMap()
        val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val failing = mutableSetOf<String>()

        @Volatile var gate: CompletableDeferred<Unit>? = null

        private suspend fun ask(what: String, channel: String? = null) {
            asked += listOfNotNull(what, channel).joinToString(" ")
            gate?.await()
            if (channel in failing) throw CoreError.Http(500)
        }

        override suspend fun channels(): List<WidgetChannel> {
            ask("channels")
            return views.keys.map { WidgetChannel(it, "Channel $it", avatarUrl = "https://img.example.org/$it", seesLive = true) }
        }

        override suspend fun days(channelId: String, window: AnalyticsWindow, lifetime: Boolean): ChannelDays {
            ask("days", channelId)
            val each = views.getValue(channelId).toLong()
            val all = generateSequence(window.from) { it.plusDays(1) }.takeWhile { it <= window.to }.toList()
            return ChannelDays(
                all.map { WidgetDay(it.toString(), each, 0, 0, 0, each * 60) },
                each * 100,
                each,
                1
            )
        }

        override suspend fun audience(channelId: String, window: AnalyticsWindow) = WidgetAudience().also { ask("audience", channelId) }

        override suspend fun top(channelId: String, window: AnalyticsWindow, limit: Int): List<WidgetVideo> {
            ask("top", channelId)
            return listOf(WidgetVideo("v", "Video of $channelId", thumbnailUrl = "https://img.example.org/v", isPublic = true, views = 5))
        }

        override suspend fun latest(channelId: String, window: AnalyticsWindow) = WidgetLatest().also { ask("latest", channelId) }

        override suspend fun live(channelId: String) = WidgetLive().also { ask("live", channelId) }
    }

    private companion object {
        const val MINE = "mine"
        const val OTHER = "other"
        const val THEIRS = "theirs"
    }
}
