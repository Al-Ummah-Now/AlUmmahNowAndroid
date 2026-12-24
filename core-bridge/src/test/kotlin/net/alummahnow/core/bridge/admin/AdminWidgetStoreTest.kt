package net.alummahnow.core.bridge.admin

import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonObject
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.widgets.WidgetOutcome
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the Admin widgets keep on the device, and when they read. */
class AdminWidgetStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private var clock = Instant.ofEpochSecond(1_798_041_600)
    private val asked = mapOf(30 to setOf(AdminFigurePart.USERS))

    private inner class Server : AdminFigureReading {
        var calls = 0
        var failure: Exception? = null
        val figures = figures("admin-summary")

        override suspend fun overview(language: String) = figures

        override suspend fun figures(figure: AdminFigure, days: Int, language: String) = figures

        override suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String): Map<Int, AdminFigures> {
            calls++
            failure?.let { throw it }
            return asked.mapValues { figures.copy(asOf = clock) }
        }
    }

    private fun figures(name: String): AdminFigures {
        val answer = checkNotNull(javaClass.getResource("/fixtures/$name.json")).readText()
        val http = AdminHttp("https://admin.example", { null })
        return HttpAdminFigures(http, { clock }).figures(FakeAdminApi.json(answer).jsonObject.getValue("result").jsonObject, "en")
    }

    private fun store() = AdminWidgetStore(folder.root) { "salt" }

    private val file get() = File(folder.root, "snapshot.json")

    @Test fun `every figure is the same after it was saved`() {
        for (name in listOf("admin-summary", "admin-summary-moderator")) {
            val figures = figures(name)
            val saved = AdminWidgetSnapshot(
                session = AdminWidgetSession.SIGNED_IN,
                readings = mapOf(30 to AdminWidgetFigures(AdminFigurePart.entries.toSet(), figures)),
                problem = WidgetProblem.OFFLINE
            )
            store().reset(saved)
            assertEquals(saved, store().snapshot.value)
        }
    }

    @Test fun `numbers of another version of the app are not read`() {
        file.writeText("""{"version":99,"session":"SIGNED_IN"}""")
        assertEquals(AdminWidgetSnapshot(), store().snapshot.value)
        file.writeText("not json")
        assertEquals(AdminWidgetSnapshot(), store().snapshot.value)
    }

    @Test fun `what fails waits longer each time and a person never waits`() = runTest {
        val store = store()
        val reader = AdminWidgetReader(store) { clock.toEpochMilli() }
        val server = Server()
        suspend fun read(round: WidgetRound = WidgetRound.BACKGROUND) = reader.read(server, asked, "en", round, store.ticket)
        assertEquals(WidgetOutcome.DONE, read())
        val had = store.snapshot.value
        assertEquals("fresh enough", WidgetOutcome.DONE to 1, read() to server.calls)
        clock += Duration.ofHours(1)
        server.failure = ReviewError.Offline()
        assertEquals(WidgetOutcome.OFFLINE, read())
        assertEquals("the figures stay", had.copy(problem = WidgetProblem.OFFLINE), store.snapshot.value)
        read()
        assertEquals("not at once again", 2, server.calls)
        clock += Duration.ofSeconds(61)
        server.failure = CoreError.Http(500)
        assertEquals(WidgetOutcome.FAILED, read())
        clock += Duration.ofSeconds(61)
        read()
        assertEquals("now two minutes", 3, server.calls)
        server.failure = null
        assertEquals(WidgetOutcome.DONE, read(WidgetRound.MANUAL))
        assertEquals(4, server.calls)
        assertNull(store.snapshot.value.problem)
    }

    @Test fun `another language or another widget is read at once`() = runTest {
        val store = store()
        val reader = AdminWidgetReader(store) { clock.toEpochMilli() }
        val server = Server()
        reader.read(server, asked, "en", WidgetRound.OPENED, store.ticket)
        reader.read(server, asked, "ar", WidgetRound.OPENED, store.ticket)
        val more = mapOf(30 to setOf(AdminFigurePart.USERS, AdminFigurePart.JOBS))
        reader.read(server, more, "ar", WidgetRound.OPENED, store.ticket)
        assertEquals(3, server.calls)
        assertNull("what no widget shows is not kept", store.snapshot.value.figures(7, asked.getValue(30)))
        assertTrue(store.snapshot.value.figures(30, asked.getValue(30)) != null)
    }

    @Test fun `who is no longer staff has no figures left`() = runTest {
        val ends = mapOf(
            ReviewError.NotStaff() to AdminWidgetSession.NOT_STAFF,
            CoreError.Http(403) to AdminWidgetSession.NOT_STAFF,
            ReviewError.PasskeyRequired() to AdminWidgetSession.PASSKEY,
            CoreError.NotSignedIn() to AdminWidgetSession.SIGNED_OUT
        )
        for ((failure, session) in ends) {
            val store = store()
            val reader = AdminWidgetReader(store) { clock.toEpochMilli() }
            store.reset(AdminWidgetSnapshot(session = AdminWidgetSession.SIGNED_IN, owner = "mark"))
            val server = Server()
            reader.read(server, asked, "en", WidgetRound.MANUAL, store.ticket)
            assertTrue("12" in file.readText())
            server.failure = failure
            assertEquals(WidgetOutcome.SIGNED_OUT, reader.read(server, asked, "en", WidgetRound.MANUAL, store.ticket))
            assertEquals(AdminWidgetSnapshot(session = session, owner = "mark"), store.snapshot.value)
            assertFalse("asOf" in file.readText())
        }
    }

    @Test fun `an answer for the account before is dropped`() = runTest {
        val store = store()
        val reader = AdminWidgetReader(store) { clock.toEpochMilli() }
        val old = store.ticket
        store.reset(AdminWidgetSnapshot())
        val server = Server()
        reader.read(server, asked, "en", WidgetRound.MANUAL, old)
        server.failure = ReviewError.NotStaff()
        reader.read(server, asked, "en", WidgetRound.MANUAL, old)
        assertEquals(AdminWidgetSnapshot(), store.snapshot.value)
    }

    @Test fun `figures are shown for a day`() {
        assertFalse(AdminWidgetSnapshot.isOver(clock, clock + Duration.ofHours(24)))
        assertTrue(AdminWidgetSnapshot.isOver(clock, clock + Duration.ofHours(25)))
    }
}
