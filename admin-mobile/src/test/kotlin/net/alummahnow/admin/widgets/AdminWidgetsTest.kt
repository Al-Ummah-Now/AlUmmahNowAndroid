package net.alummahnow.admin.widgets

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.TextView
import androidx.annotation.IdRes
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import java.io.File
import java.time.Instant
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
import net.alummahnow.admin.AdminContainer
import net.alummahnow.admin.AdminServices
import net.alummahnow.admin.FakeServices
import net.alummahnow.admin.FakeSession
import net.alummahnow.admin.MainActivity
import net.alummahnow.admin.R
import net.alummahnow.admin.SampleBoard
import net.alummahnow.admin.SampleServer
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.only
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminFigureReading
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminPart
import net.alummahnow.core.bridge.admin.AdminUsers
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.core.bridge.admin.ReviewError
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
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
@Config(sdk = [35], application = AdminWidgetsTest.App::class, shadows = [ThreadSafeAppWidgetManager::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdminWidgetsTest {
    class App :
        android.app.Application(),
        AdminWidgetsHost {
        var held: AdminWidgets? = null
        override val adminWidgets get() = held
    }

    private val app = ApplicationProvider.getApplicationContext<App>()
    private val manager = shadowOf(AppWidgetManager.getInstance(app))
    private val saved = File(app.noBackupFilesDir, "admin-widgets/snapshot.json")
    private val session = FakeSession(userId = "u1")
    private var clock = WidgetFixture.NOW.toEpochMilli()
    private val server = Server()
    private val open = MutableStateFlow<AdminServices>(Brand("first", session, server))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val widgets get() = app.adminWidgets!!

    private fun account(id: String) = StudioAccount(id, "Person $id", "$id@example.org", null, null, needsReauth = false)

    /** One brand of the app: its own session and its own figures. */
    private inner class Brand(
        override val brandId: String,
        override val session: FakeSession,
        figures: AdminFigureReading,
        base: AdminServices = FakeServices(app, session = session)
    ) : AdminServices by base {
        private val rest = SampleServer(WidgetFixture.NOW)
        override val board = BoardServices(figures, rest, rest, rest, rest, rest, "https://site.example") { null }
    }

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

    private fun create() = AdminWidgets(app, open, "1", MainActivity::class.java, scope, now = { clock })

    private fun place(kind: AdminWidgetKind, choice: AdminWidgetChoice = AdminWidgetChoice()): Int =
        manager.createWidget(kind.provider, WidgetR.layout.widget_starting).also { widgets.settings.choose(it, choice) }

    private fun said(id: Int, @IdRes view: Int): String? =
        manager.getViewFor(id).findViewById<TextView>(view)?.takeIf { it.visibility == TextView.VISIBLE }?.text?.toString()

    private fun number(id: Int) = said(id, WidgetR.id.widget_number)

    private fun title(id: Int) = said(id, WidgetR.id.widget_message_title)

    private fun text(id: Int) = app.getString(id)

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
        while (work.getWorkInfosForUniqueWork(AdminWidgetSchedule.now).get().any { !it.state.isFinished }) delay(20)
    }

    @Test
    fun `widgets share one reading and each keeps its own period`() = runBlocking {
        val users = place(AdminWidgetKind.USERS)
        place(AdminWidgetKind.NEWSLETTER)
        place(AdminWidgetKind.VIEWS, AdminWidgetChoice(days = 7))
        server.asked.clear()
        widgets.refresh(WidgetRound.MANUAL)
        assertEquals("111", number(users))
        assertEquals(
            listOf(mapOf(30 to setOf(AdminFigurePart.USERS, AdminFigurePart.NEWSLETTER), 7 to setOf(AdminFigurePart.VIEWS))),
            server.asked
        )
    }

    @Test
    fun `another account takes the numbers of the one before away at once`() = runBlocking {
        widgets.start()
        val id = place(AdminWidgetKind.USERS)
        widgets.refresh(WidgetRound.BACKGROUND)
        eventually("theirs") { number(id) == "111" }
        server.gate = CompletableDeferred()
        session.active.value = account("u2")
        eventually("empty until the new account's numbers are here") { number(id) == null }
        // The file goes away before the new one is written.
        eventually("nothing of theirs is kept") { THEIRS !in saved.readText() }
        assertFalse("no account is named", "u2" in saved.readText())
        server.gate!!.complete(Unit)
        eventually("the new account's own") { number(id) == "222" }
    }

    @Test
    fun `an update that is the first to see another account clears the widgets before it asks`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        placingIsOver()
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals("111", number(id))
        server.asked.clear()
        var before: String? = "not asked"
        server.onAsk = { before = number(id) }
        session.active.value = account("u2")
        widgets.refresh(WidgetRound.BACKGROUND)
        assertEquals(1, server.asked.size)
        assertNull("nothing of the account before as the request leaves", before)
        assertEquals("222", number(id))
    }

    @Test
    fun `another brand is another account`() = runBlocking {
        widgets.start()
        val id = place(AdminWidgetKind.USERS)
        widgets.refresh(WidgetRound.BACKGROUND)
        val other = Server().also { it.gate = CompletableDeferred() }
        // The same person, signed in to both.
        open.value = Brand("second", FakeSession(userId = "u1"), other)
        eventually("empty") { number(id) == null }
        other.gate!!.complete(Unit)
        eventually("the other brand's") { number(id) == "111" }
        assertTrue(other.asked.isNotEmpty())
    }

    @Test
    fun `an answer that comes after signing out is dropped`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        placingIsOver()
        widgets.start()
        eventually("signed in") { title(id) != text(R.string.admin_widget_signed_out) }
        server.asked.clear()
        server.gate = CompletableDeferred()
        val reading = async(Dispatchers.Default) { widgets.refresh(WidgetRound.MANUAL) }
        eventually("on its way") { server.asked.isNotEmpty() }
        session.active.value = null
        eventually("signed out") { title(id) == text(R.string.admin_widget_signed_out) }
        server.gate!!.complete(Unit)
        reading.await()
        assertEquals(AdminWidgetSnapshot(), widgets.snapshot.value)
        eventually("still signed out") { title(id) == text(R.string.admin_widget_signed_out) }
    }

    @Test
    fun `numbers of an account that signed out while the app was not running are gone at the next start`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        widgets.refresh(WidgetRound.BACKGROUND)
        assertTrue(THEIRS in saved.readText())
        placingIsOver()
        session.active.value = null
        app.held = create()
        widgets.start()
        assertFalse("before anything is drawn", THEIRS in saved.readText())
        eventually("drawn") { title(id) == text(R.string.admin_widget_signed_out) }
    }

    @Test
    fun `someone who is no longer staff keeps no numbers`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        widgets.refresh(WidgetRound.BACKGROUND)
        server.failure = ReviewError.NotStaff()
        widgets.refresh(WidgetRound.MANUAL)
        assertEquals(text(R.string.admin_widget_not_staff), title(id))
        assertFalse(THEIRS in saved.readText())
        server.failure = null
        widgets.refresh(WidgetRound.MANUAL)
        assertEquals("on the staff again", "111", number(id))
    }

    @Test
    fun `without a connection the numbers stay for a day and then go`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        placingIsOver()
        widgets.refresh(WidgetRound.BACKGROUND)
        server.failure = ReviewError.Offline()
        clock += TimeUnit.HOURS.toMillis(23)
        widgets.refresh(WidgetRound.MANUAL)
        assertEquals("111", number(id))
        val redraw = WorkManager.getInstance(app).getWorkInfosForUniqueWork(AdminWidgetSchedule.redraw).get()
        assertEquals("a drawing waits for the day to be over", 1, redraw.count { it.state == WorkInfo.State.ENQUEUED })
        clock += TimeUnit.HOURS.toMillis(2)
        val worker = TestListenableWorkerBuilder<AdminWidgetWorker>(app).setInputData(workDataOf(WidgetTimes.ONLY_DRAW to true)).build()
        val asked = server.asked.size
        assertEquals(ListenableWorker.Result.success(), worker.doWork())
        assertEquals("it asks nothing", asked, server.asked.size)
        assertEquals(text(R.string.admin_widget_expired), title(id))
    }

    @Test
    fun `tapping refresh says so at once and two taps are one reading`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        widgets.refresh(WidgetRound.BACKGROUND)
        server.asked.clear()
        val at = clock
        clock += 500
        widgets.refresh(WidgetRound.MANUAL, askedAt = at)
        widgets.refresh(WidgetRound.MANUAL, askedAt = at + 200)
        assertEquals(1, server.asked.size)
        assertFalse(said(id, WidgetR.id.widget_stamp) == app.getString(WidgetR.string.widget_updating))
    }

    @Test
    fun `only by hand asks nothing by itself`() = runBlocking {
        fun regular() = WorkManager.getInstance(app).getWorkInfosForUniqueWork(AdminWidgetSchedule.regular).get()
            .firstOrNull { it.state == WorkInfo.State.ENQUEUED }
        place(AdminWidgetKind.USERS)
        widgets.setPace(WidgetPace.LIVE)
        eventually("the most often the system runs work") {
            regular()?.periodicityInfo?.repeatIntervalMillis == TimeUnit.MINUTES.toMillis(15)
        }
        widgets.setPace(WidgetPace.MANUAL)
        eventually("nothing planned") { regular() == null }
    }

    @Test
    fun `the work tries again when it could not read`() = runBlocking {
        val id = place(AdminWidgetKind.USERS)
        placingIsOver()
        fun worker(attempt: Int) = TestListenableWorkerBuilder<AdminWidgetWorker>(app).setRunAttemptCount(attempt).build()
        assertEquals(ListenableWorker.Result.success(), worker(0).doWork())
        server.failure = CoreError.Http(500)
        clock += TimeUnit.HOURS.toMillis(1)
        assertEquals(ListenableWorker.Result.retry(), worker(0).doWork())
        assertEquals("the old numbers stay", "111", number(id))
    }

    @Test
    fun `the choices are kept by the app and go with their widget`() = runBlocking {
        val mine = AdminWidgetChoice(90, AdminWidgetPreset.COSTS)
        val id = place(AdminWidgetKind.VIEWS, mine)
        assertEquals(mine, AdminWidgetSettings(app).choice(id))
        widgets.settings.renumber(intArrayOf(id), intArrayOf(900))
        assertEquals(mine, widgets.settings.choice(900))
        assertEquals(AdminWidgetChoice(), widgets.settings.choice(id))
        widgets.removed(intArrayOf(900))
        assertEquals(AdminWidgetChoice(), widgets.settings.choice(900))
    }

    @Test
    fun `a widget added from the app gets the choice it was added with`() {
        val id = place(AdminWidgetKind.OVERVIEW)
        val wanted = AdminWidgetChoice(preset = AdminWidgetPreset.CRITICAL)
        val pinned = Intent(app, AdminWidgetReceiver::class.java).setAction(AdminWidgetReceiver.ACTION_PINNED)
            .put(wanted).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        AdminWidgetReceiver().onReceive(app, pinned)
        eventually("chosen") { widgets.settings.choice(id) == wanted }
    }

    @Test
    fun `a tap opens the widget's own page and period`() = runBlocking {
        val id = place(AdminWidgetKind.VISITS, AdminWidgetChoice(days = 7))
        widgets.refresh(WidgetRound.BACKGROUND)
        val card = manager.getViewFor(id).let { view -> view.findViewById<android.view.View>(android.R.id.background) ?: view }
        card.performClick()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, opened.component?.className)
        assertEquals(AdminTap(AdminPagePath.Figures(AdminFigure.VISITS), 7), AdminWidgets.tapOf(opened.data))
    }

    @Test
    fun `every page has an address and no other address opens one`() {
        val pages = listOf(AdminPagePath.Overview, AdminPagePath.Site, AdminPagePath.Live) +
            AdminFigure.entries.map(AdminPagePath::Figures) + AdminWaitingKind.entries.map(AdminPagePath::Waiting)
        assertEquals(pages, pages.map { AdminPagePath.of(it.path) })
        assertEquals("a period no page has", AdminTap(AdminPagePath.Overview, 30), tap("widget://page/overview?days=5"))
        listOf("widget://page/people", "widget://other/overview", "https://page/overview", "widget:page").forEach {
            assertNull(it, tap(it))
        }
        assertNull(AdminWidgets.tapOf(null))
    }

    private fun tap(address: String) = AdminWidgets.tapOf(Uri.parse(address))

    /** A widget without its receiver would be missing from the picker, and one in a build without the pages would stay empty. */
    @Test
    fun `the build has the widgets exactly when it has their pages`() {
        assertEquals(AdminContainer.WHOLE, app.resources.getBoolean(R.bool.admin_widgets))
        val flags = PackageManager.GET_META_DATA or PackageManager.MATCH_DISABLED_COMPONENTS
        AdminWidgetKind.entries.forEach {
            val receiver = app.packageManager.getReceiverInfo(ComponentName(app, it.provider), flags)
            assertEquals("$it", app.getString(it.label), app.getString(receiver.labelRes))
            assertNotNull("$it", receiver.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER).takeIf { id -> id != 0 })
            assertFalse("only the system may call it", receiver.exported)
        }
    }

    /** Each account has its own number of users. */
    private inner class Server : AdminFigureReading {
        val asked: MutableList<Map<Int, Set<AdminFigurePart>>> = Collections.synchronizedList(mutableListOf())
        var onAsk: () -> Unit = {}

        @Volatile var failure: Exception? = null

        @Volatile var gate: CompletableDeferred<Unit>? = null

        override suspend fun overview(language: String): AdminFigures = error("the pages' own")

        override suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures = error("the pages' own")

        override suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String): Map<Int, AdminFigures> {
            val total = if (open.value.session.active.value?.userId == "u2") 222L else 111L
            this.asked += asked
            onAsk()
            gate?.await()
            failure?.let { throw it }
            val all = SampleBoard(false, Instant.ofEpochMilli(clock)).figures()
            val users = (all.users as AdminPart.Ok<AdminUsers>).it.copy(total = total)
            return asked.mapValues { (_, parts) -> all.copy(users = AdminPart.Ok(users)).only(parts) }
        }
    }

    private companion object {
        /** The first account's number as it is saved. */
        const val THEIRS = "\"total\":111,"
    }
}
