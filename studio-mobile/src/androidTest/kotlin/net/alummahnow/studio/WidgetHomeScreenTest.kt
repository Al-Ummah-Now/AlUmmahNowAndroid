package net.alummahnow.studio

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.ParcelFileDescriptor
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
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
import net.alummahnow.core.bridge.studio.widgets.WidgetSource
import net.alummahnow.core.bridge.studio.widgets.WidgetStream
import net.alummahnow.core.bridge.studio.widgets.WidgetVideo
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.feature.studio.widgets.StudioWidgetConfigActivity
import net.alummahnow.feature.studio.widgets.StudioWidgets
import net.alummahnow.feature.studio.widgets.StudioWidgetsActivity
import net.alummahnow.feature.studio.widgets.StudioWidgetsApp
import net.alummahnow.feature.studio.widgets.WidgetChoice
import net.alummahnow.feature.studio.widgets.WidgetKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Adds widgets of two channels to the emulator's own home screen the way a person does (the app asks, the launcher's dialog
 * is accepted) and lets the launcher draw them, in English and Arabic, dark and light. The account, the channels and the
 * figures are made up, and nothing is asked of a server.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class WidgetHomeScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val app = instrumentation.targetContext.applicationContext as StudioApplication
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val session = MutableStateFlow<StudioAccount?>(StudioAccount("demo", "Demo", null, null, MADINAH, needsReauth = false))

    /** The app's widgets with a made-up session: the launcher cannot tell it from the app's own. */
    private val demo = StudioWidgets(
        app,
        StudioWidgetsApp(session, {
            Demo
        }, app.container.siteTheme, app.container.displayPrefs, BuildConfig.WEB_HOST, "demo", MainActivity::class.java),
        scope,
        folder = File(app.cacheDir, "demo-widgets"),
        fetch = ::picture
    )

    /** The button in the launcher's dialog, not one of the app's own with the same words. */
    private val launcherAdd = By.text(ADD).pkg(Pattern.compile("(?!${Pattern.quote(app.packageName)}$).*"))

    @After
    fun tearDown() {
        scope.cancel()
        shell("cmd uimode night no")
        AppLanguage.set(app, null)
    }

    @Test
    fun widgetsOfTwoChannelsOnTheHomeScreen() {
        // The system takes two previews an hour for each widget; this shows them in two languages within minutes.
        shell("device_config put systemui generated_preview_api_max_calls_per_interval 50")
        shell("cmd uimode night yes")
        val wanted = listOf(
            WidgetKind.VIEWS to WidgetChoice(MADINAH, WidgetPeriod.DAYS_28),
            WidgetKind.SUBSCRIBERS to WidgetChoice(MADINAH, WidgetPeriod.DAYS_28),
            WidgetKind.SUBSCRIBERS to WidgetChoice(JOURNEYS, WidgetPeriod.DAYS_28),
            WidgetKind.CHANNEL to WidgetChoice(JOURNEYS, WidgetPeriod.DAYS_7),
            WidgetKind.TOP to WidgetChoice(MADINAH, WidgetPeriod.DAYS_28)
        )
        wanted.forEachIndexed { i, (kind, choice) -> add(kind, choice, placed = i + 1) }
        assertEquals(
            "each keeps its own channel and period",
            wanted.toSet(),
            app.container.widgets.widgets().map {
                it.kind to it.choice
            }.toSet()
        )

        for (language in listOf("en", "ar")) {
            AppLanguage.set(app, language)
            shell("cmd uimode night yes")
            picker(language)
            for (night in listOf(true, false)) {
                shell("cmd uimode night ${if (night) "yes" else "no"}")
                home("home-$language-${if (night) "dark" else "light"}", if (language == "ar") "رحلات الأندلس" else "Journeys")
            }
        }
        shell("cmd uimode night yes")
        config()
    }

    private fun add(kind: WidgetKind, choice: WidgetChoice, placed: Int) {
        ActivityScenario.launch<StudioWidgetsActivity>(StudioWidgetsActivity.intent(app, choice)).use {
            device.wait(Until.hasObject(By.pkg(app.packageName).depth(0)), WAIT_MS)
            assertTrue("the launcher takes widgets from apps", app.container.widgets.canAdd)
            assertTrue(app.container.widgets.add(kind, choice))
            assertNotNull("the launcher asks", device.wait(Until.findObject(launcherAdd), WAIT_MS))
            assertTrue("the launcher takes the press", accept(picture = "add-dialog".takeIf { placed == 1 }))
            val until = System.currentTimeMillis() + WAIT_MS
            fun there() = app.container.widgets.widgets().let { all ->
                all.size == placed &&
                    all.any { it.kind == kind && it.choice == choice }
            }
            while (!there() && System.currentTimeMillis() < until) Thread.sleep(POLL_MS)
            assertTrue("$kind is on the home screen with its choice", there())
        }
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

    /** Every page of the home screen that has widgets. */
    private fun home(name: String, channel: String) {
        // The launcher comes back on the page it was left on: back to its first, and home again from what is before that.
        device.pressHome()
        Thread.sleep(SETTLE_MS)
        repeat(PAGES) { turn(forward = false) }
        device.pressHome()
        device.waitForIdle()
        // The app draws them signed out once more as the language or the mode changes; the made-up ones come last.
        Thread.sleep(SETTLE_MS)
        runBlocking { demo.refresh(WidgetRound.MANUAL) }
        Thread.sleep(SETTLE_MS)
        var seen = false
        repeat(PAGES) { page ->
            shot("$name-${page + 1}")
            seen = seen || device.hasObject(By.textContains(channel))
            turn(forward = true)
        }
        assertTrue("$channel on the home screen", seen)
    }

    private fun config() {
        val id = app.container.widgets.widgets().first { it.kind == WidgetKind.VIEWS }.id
        ActivityScenario.launch<StudioWidgetConfigActivity>(StudioWidgetConfigActivity.intent(app, id)).use {
            device.wait(Until.hasObject(By.pkg(app.packageName).depth(0)), WAIT_MS)
            Thread.sleep(SETTLE_MS)
            shot("config-signed-out")
        }
    }

    private fun turn(forward: Boolean) {
        val (from, to) = (device.displayWidth * 9 / 10 to device.displayWidth / 10).let { if (forward) it else it.second to it.first }
        // Below the widgets, above the dock.
        val y = device.displayHeight * 66 / 100
        device.swipe(from, y, to, y, SWIPE_STEPS)
        device.waitForIdle()
        Thread.sleep(SETTLE_MS)
    }

    /** The system's own picker with the app's previews. The way into it is the launcher's, so only its picture is taken. */
    private fun picker(language: String) {
        // Opening Studio hands the system the previews in the new language.
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(SETTLE_MS * 2)
        device.pressHome()
        Thread.sleep(SETTLE_MS)
        val x = device.displayWidth / 2
        val y = device.displayHeight * 74 / 100
        device.swipe(x, y, x, y, LONG_PRESS_STEPS)
        device.wait(Until.findObject(By.text("Widgets")), WAIT_MS)?.click()
        Thread.sleep(SETTLE_MS)
        // The launcher may still know the app by its name in the other language.
        for (query in listOf(AppLanguage.wrap(app).getString(app.applicationInfo.labelRes), "Studio", "استوديو")) {
            device.wait(Until.findObject(By.clazz("android.widget.EditText")), WAIT_MS)?.text = query
            Thread.sleep(SETTLE_MS)
            if (!device.hasObject(By.textStartsWith("No widgets"))) break
        }
        // The app's row opens to its previews.
        device.findObject(By.clazz("android.widget.TextView").text(Pattern.compile(".+ (Studio|استوديو).*|استوديو .+")))?.click()
        Thread.sleep(SETTLE_MS)
        shot("picker-$language-1")
        device.swipe(x, device.displayHeight * 8 / 10, x, device.displayHeight * 3 / 10, SWIPE_STEPS)
        Thread.sleep(SETTLE_MS)
        shot("picker-$language-2")
        device.pressHome()
    }

    private fun shot(name: String) {
        val dir =
            InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: app.getExternalFilesDir(null)!!
        assertTrue(device.takeScreenshot(File(dir, "widgets-$name.png")))
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private object Demo : WidgetSource {
        override suspend fun channels() = listOf(
            WidgetChannel(MADINAH, "Madinah Diaries", mapOf("ar" to "يوميات المدينة"), "demo:210"),
            WidgetChannel(JOURNEYS, "Journeys Through Andalusia", mapOf("ar" to "رحلات الأندلس"), "demo:20")
        )

        override suspend fun days(channelId: String, window: AnalyticsWindow, lifetime: Boolean): ChannelDays {
            val scale = if (channelId == MADINAH) 620 else 94
            val days = generateSequence(window.from) { it.plusDays(1) }.takeWhile { it <= window.to }.toList().mapIndexed { i, day ->
                val views = (scale * (1.2 + 0.35 * sin(i * 0.8) + 0.2 * sin(i * 2.7))).toLong()
                WidgetDay(day.toString(), views, views / 18, views / 90, views / 70, views * 215)
            }
            return ChannelDays(days, scale * 640L, scale * 41L, 164)
        }

        override suspend fun audience(channelId: String, window: AnalyticsWindow) = WidgetAudience()

        override suspend fun top(channelId: String, window: AnalyticsWindow, limit: Int) = listOf(
            "A walk around the Prophet's Mosque before dawn" to "جولة حول المسجد النبوي قبل الفجر",
            "The date markets of Madinah, from farm to stall" to "أسواق التمور في المدينة من المزرعة إلى البائع",
            "How the old quarter is being restored" to "كيف يُرمم الحي القديم"
        ).mapIndexed { i, (en, ar) ->
            WidgetVideo(
                "video-$i",
                en,
                mapOf("ar" to ar),
                "demo:${40 + i * 70}",
                isPublic = true,
                views = 5_600L / (i + 1),
                averageViewSeconds = 300.0
            )
        }

        override suspend fun latest(channelId: String, window: AnalyticsWindow) = WidgetLatest()

        override suspend fun live(channelId: String) = WidgetLive(next = WidgetStream("next"))
    }

    private companion object {
        const val MADINAH = "11111111-1111-4111-8111-111111111111"
        const val JOURNEYS = "22222222-2222-4222-8222-222222222222"
        const val WAIT_MS = 15_000L
        const val SETTLE_MS = 2_000L
        const val POLL_MS = 250L
        const val PRESS_MS = 5_000L
        const val SWIPE_STEPS = 20
        const val PAGES = 3
        const val LONG_PRESS_STEPS = 150
        val ADD: Pattern = Pattern.compile("add (automatically|to home screen)", Pattern.CASE_INSENSITIVE)

        /** A plain drawn picture in the hue the address names. */
        fun picture(url: String): Bitmap = createBitmap(320, 180).also {
            val hue = url.substringAfter(':').toFloat()
            val from = Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.75f))
            val to = Color.HSVToColor(floatArrayOf(hue, 0.6f, 0.35f))
            Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 180f, from, to, Shader.TileMode.CLAMP) })
        }
    }
}
