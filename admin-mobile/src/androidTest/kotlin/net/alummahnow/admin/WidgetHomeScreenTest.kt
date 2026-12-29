package net.alummahnow.admin

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.regex.Pattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.widgets.AdminWidgetChoice
import net.alummahnow.admin.widgets.AdminWidgetKind
import net.alummahnow.admin.widgets.AdminWidgetPreset
import net.alummahnow.admin.widgets.AdminWidgetSample
import net.alummahnow.admin.widgets.AdminWidgets
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminFigureReading
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Adds widgets to the emulator's own home screen the way a person does (the app asks, the launcher's dialog is accepted) and lets
 * the launcher draw them, in English and Arabic, dark and light. The account and the figures are made up, and nothing is asked of
 * a server.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class WidgetHomeScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.applicationContext as AdminApplication
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val placed get() = checkNotNull(app.adminWidgets)

    /** The app's widgets with a made-up session: the launcher cannot tell it from the app's own. */
    private val demo =
        AdminWidgets(app, MutableStateFlow(Demo()), "demo", MainActivity::class.java, scope, folder = File(app.cacheDir, "demo"))

    /** The button in the launcher's dialog, not one of the app's own with the same words. */
    private val launcherAdd = By.text(ADD).pkg(Pattern.compile("(?!${Pattern.quote(app.packageName)}$).*"))

    @After
    fun tearDown() {
        scope.cancel()
        shell("cmd uimode night no")
        AdminPrefs(app).language = null
    }

    @Test
    fun widgetsOnTheHomeScreen() {
        val wanted = listOf(
            AdminWidgetKind.OVERVIEW to AdminWidgetChoice(),
            AdminWidgetKind.COSTS to AdminWidgetChoice(),
            AdminWidgetKind.HEALTH to AdminWidgetChoice(),
            AdminWidgetKind.VISITS to AdminWidgetChoice(days = 7),
            AdminWidgetKind.OVERVIEW to AdminWidgetChoice(preset = AdminWidgetPreset.ANALYTICS)
        )
        wanted.forEachIndexed { i, (kind, choice) -> add(kind, choice, count = i + 1) }
        assertEquals("each keeps its own choice", wanted.toSet(), placed.widgets().map { it.kind to it.choice }.toSet())

        for (language in listOf("en", "ar")) {
            AdminPrefs(app).language = language
            for (night in listOf(true, false)) {
                shell("cmd uimode night ${if (night) "yes" else "no"}")
                home("$language-${if (night) "dark" else "light"}", if (language == "ar") "التكاليف" else "Costs") {
                    demo.refresh(WidgetRound.MANUAL)
                }
            }
            home("signed-out-$language", if (language == "ar") "لم تسجّل الدخول" else "Signed out") { placed.draw() }
        }
    }

    private fun add(kind: AdminWidgetKind, choice: AdminWidgetChoice, count: Int) {
        ActivityScenario.launch(MainActivity::class.java).use {
            device.wait(Until.hasObject(By.pkg(app.packageName).depth(0)), WAIT_MS)
            assertTrue("the launcher takes widgets from apps", placed.canAdd)
            assertTrue(placed.add(kind, choice))
            assertNotNull("the launcher asks", addButton())
            assertTrue("the launcher takes the press", accept(picture = "add-dialog".takeIf { count == 1 }))
            val until = System.currentTimeMillis() + WAIT_MS
            fun there() = placed.widgets().let { all -> all.size == count && all.any { it.kind == kind && it.choice == choice } }
            while (!there() && System.currentTimeMillis() < until) Thread.sleep(POLL_MS)
            assertTrue("$kind is on the home screen with its choice", there())
        }
    }

    /** The launcher's own button. A slow emulator may say first that its launcher is not responding: it is given time. */
    private fun addButton(): UiObject2? {
        val until = System.currentTimeMillis() + LAUNCHER_WAIT_MS
        while (System.currentTimeMillis() < until) {
            val patience = device.findObject(By.res("android", "aerr_wait"))
            if (patience != null) patience.click() else device.findObject(launcherAdd)?.let { return it }
            Thread.sleep(POLL_MS)
        }
        return null
    }

    /**
     * Presses the launcher's button the way a person does: once it can be seen. The launcher names its dialog to accessibility
     * before the dialog is on the screen, and Android drops a press made in between, so a press counts once the dialog has gone.
     */
    private fun accept(picture: String?): Boolean {
        val until = System.currentTimeMillis() + WAIT_MS
        var toTake = picture
        while (System.currentTimeMillis() < until) {
            val button = device.findObject(launcherAdd)?.visibleBounds
            if (button != null && drawn(button)) {
                toTake?.let(::shot)
                toTake = null
                device.click(button.centerX(), button.centerY())
                if (device.wait(Until.gone(launcherAdd), PRESS_MS) == true) return true
            }
            Thread.sleep(POLL_MS)
        }
        return false
    }

    /** The screen shows something in [place], not one flat colour. */
    private fun drawn(place: Rect): Boolean {
        val screen = instrumentation.uiAutomation.takeScreenshot()?.copy(Bitmap.Config.ARGB_8888, false) ?: return false
        if (place.isEmpty || !Rect(0, 0, screen.width, screen.height).contains(place)) return false
        val pixels = IntArray(place.width() * place.height())
        screen.getPixels(pixels, 0, place.width(), place.left, place.top, place.width(), place.height())
        return pixels.any { it != pixels.first() }
    }

    /** Every page of the home screen that has widgets, one of which says [words]. */
    private fun home(name: String, words: String, draw: suspend () -> Unit) {
        // The launcher comes back on the page it was left on: back to its first, and home again from what is before that.
        device.pressHome()
        Thread.sleep(SETTLE_MS)
        repeat(PAGES) { turn(forward = false) }
        device.pressHome()
        device.waitForIdle()
        // The app draws them signed out as the mode changes; what this picture is of comes last.
        Thread.sleep(SETTLE_MS)
        runBlocking { draw() }
        Thread.sleep(SETTLE_MS)
        var seen = false
        repeat(PAGES) { page ->
            shot("home-$name-${page + 1}")
            seen = seen || device.hasObject(By.textContains(words)) || device.hasObject(By.descContains(words))
            turn(forward = true)
        }
        assertTrue("“$words” on the home screen", seen)
    }

    private fun turn(forward: Boolean) {
        val (from, to) = (device.displayWidth * 9 / 10 to device.displayWidth / 10).let { if (forward) it else it.second to it.first }
        // Below the widgets, above the dock.
        val y = device.displayHeight * 66 / 100
        device.swipe(from, y, to, y, SWIPE_STEPS)
        device.waitForIdle()
        Thread.sleep(SETTLE_MS)
    }

    private fun shot(name: String) {
        val dir =
            InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: app.getExternalFilesDir(null)!!
        assertTrue(device.takeScreenshot(File(dir, "admin-widgets-$name.png")))
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private inner class Demo(base: AdminServices = FakeServices(app)) : AdminServices by base {
        override val board = BoardServices(Figures(), none(), none(), none(), none(), none(), "https://site.example") { null }
    }

    private inner class Figures : AdminFigureReading {
        private fun all() = AdminWidgetSample.snapshot(AdminLocale.wrap(app).resources, Instant.now()).readings.mapValues {
            it.value.figures
        }

        override suspend fun overview(language: String): AdminFigures = all().values.first()

        override suspend fun figures(figure: AdminFigure, days: Int, language: String): AdminFigures = all().getValue(days)

        override suspend fun widgets(asked: Map<Int, Set<AdminFigurePart>>, language: String) = all().filterKeys { it in asked }
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val LAUNCHER_WAIT_MS = 60_000L
        const val SETTLE_MS = 2_000L
        const val POLL_MS = 250L
        const val PRESS_MS = 5_000L
        const val SWIPE_STEPS = 20
        const val PAGES = 3
        val ADD: Pattern = Pattern.compile("add (automatically|to home screen)", Pattern.CASE_INSENSITIVE)

        /** What the widgets never ask. */
        inline fun <reified T> none(): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, call, _ -> error(call.name) } as T
    }
}
