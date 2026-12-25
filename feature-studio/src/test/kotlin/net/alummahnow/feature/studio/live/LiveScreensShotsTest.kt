package net.alummahnow.feature.studio.live

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.studio.LiveChatLine
import net.alummahnow.core.bridge.studio.LiveIngest
import net.alummahnow.core.bridge.studio.LiveStreamDraft
import net.alummahnow.core.bridge.studio.LiveStreamKey
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.Device
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.shoot
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every state of the Go live and encoder pages, on a phone and a tablet, in English and Arabic. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class LiveScreensShotsTest {
    private val back = LiveDevice("0", null, LiveDeviceKind.BACK_CAMERA)
    private val front = LiveDevice("1", null, LiveDeviceKind.FRONT_CAMERA)
    private val microphone = LiveDevice("2", null, LiveDeviceKind.BUILT_IN_MICROPHONE)

    private fun title(lang: Lang) = if (lang == Lang.AR) "أذكار المساء" else "Evening adhkar"

    private fun setup(lang: Lang) = LiveSessionState(
        step = LiveStep.SETUP,
        owner = LiveOwner("u1", "c1"),
        draft = LiveStreamDraft(title(lang)),
        cameras = listOf(back, front),
        camera = back,
        microphones = listOf(microphone, LiveDevice("3", "Buds", LiveDeviceKind.BLUETOOTH)),
        microphone = microphone,
        hasTorch = true
    )

    private fun chat(lang: Lang) = if (lang == Lang.AR) {
        listOf(
            LiveChatLine("1", "مريم حداد", text = "السلام عليكم من جدة"),
            LiveChatLine("2", "عمر صالح", text = "الصوت واضح، جزاكم الله خيرًا"),
            LiveChatLine("3", "يوسف علي", text = "أي الأذكار يأتي بعد هذا؟")
        )
    } else {
        listOf(
            LiveChatLine("1", "Maryam Haddad", text = "Assalamu alaikum from Jeddah"),
            LiveChatLine("2", "Omar Saleh", text = "The sound is clear, jazakum Allah khayran"),
            LiveChatLine("3", "Yusuf Ali", text = "Which adhkar comes after this one?")
        )
    }

    private fun onAir(lang: Lang) = setup(lang).copy(
        step = LiveStep.ON_AIR,
        streamId = "s1",
        startedAtMs = NOW - 754_000,
        viewers = 128,
        isChatOpen = true,
        chat = chat(lang)
    )

    private fun page(
        name: String,
        page: GoLivePage = GoLivePage(),
        devices: List<Device> = Device.entries,
        fontScale: Float = 1f,
        mode: ThemeMode = ThemeMode.DARK,
        state: (Lang) -> LiveSessionState
    ) = eachLanguage(devices) { lang, device ->
        shoot("live_$name", lang, mode, device) {
            AtNow(fontScale) { GoLiveScreen(state(lang), page, GoLiveActions()) { StudioScene(it) } }
        }
    }

    private fun eachLanguage(devices: List<Device> = Device.entries, block: (Lang, Device) -> Unit) =
        devices.forEach { device -> Lang.entries.forEach { block(it, device) } }

    @Composable
    private fun AtNow(fontScale: Float = 1f, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalNowMs provides { NOW },
            LocalDensity provides Density(density.density, fontScale),
            content = content
        )
    }

    @Test fun setup() = page("setup") { setup(it) }

    @Test fun setupLight() = page("setup", mode = ThemeMode.LIGHT) { setup(it) }

    @Test fun setupLargeFont() = page("setup_large_font", fontScale = 2f) { setup(it) }

    @Test fun setupProblem() = page("setup_problem") {
        setup(it).copy(draft = LiveStreamDraft(), isTitleMissing = true, problem = LiveProblem.PROVIDER)
    }

    @Test fun cameraRefused() = page("camera_refused") {
        setup(it).copy(cameras = emptyList(), camera = null, problem = LiveProblem.CAMERA_DENIED)
    }

    @Test fun microphoneRefusedForGood() =
        page("microphone_settings", GoLivePage(mustUseSettings = true, areNotificationsOn = false)) {
            setup(it).copy(problem = LiveProblem.MICROPHONE_DENIED)
        }

    @Test fun starting() = page("starting") { setup(it).copy(step = LiveStep.STARTING) }

    @Test fun onAir() = page("onair") { onAir(it) }

    @Test fun onAirLargeFont() = page("onair_large_font", fontScale = 2f) { onAir(it) }

    @Test fun onAirMutedWithChat() = page("chat", GoLivePage(isChatToggled = true), devices = listOf(Device.PHONE)) {
        onAir(it).copy(isMuted = true, chatText = if (it == Lang.AR) "وعليكم السلام" else "Wa alaikum assalam")
    }

    @Test fun mutedWithLightAndNoChat() = page("muted") {
        onAir(it).copy(isMuted = true, isTorchOn = true, isChatOpen = false, viewers = 12_400)
    }

    @Test fun weak() = page("weak") { onAir(it).copy(connection = LiveConnection.WEAK) }

    @Test fun reconnecting() = page("reconnecting") { onAir(it).copy(connection = LiveConnection.RECONNECTING) }

    @Test fun paused() = page("paused") { onAir(it).copy(connection = LiveConnection.PAUSED_IN_USE) }

    @Test fun end() = page("end", GoLivePage(isEndAsked = true)) { onAir(it) }

    @Test fun endLargeFont() = page("end_large_font", GoLivePage(isEndAsked = true), listOf(Device.PHONE), fontScale = 2f) { onAir(it) }

    @Test fun ending() = page("ending") { onAir(it).copy(step = LiveStep.ENDING) }

    @Test fun stopped() = page("stopped") { onAir(it).copy(step = LiveStep.STOPPED, problem = LiveProblem.CAMERA_FAILED) }

    @Test fun endNotConfirmed() = page("end_not_confirmed") {
        onAir(it).copy(step = LiveStep.STOPPED, problem = LiveProblem.END_NOT_CONFIRMED)
    }

    @Test fun leftOver() = page("left_over") { onAir(it).copy(step = LiveStep.LEFT_OVER) }

    @Test fun ended() = eachLanguage { lang, device ->
        shoot("live_ended", lang, ThemeMode.DARK, device) { AtNow { LiveEndedScreen(ended(lang), onChannel = {}, onDone = {}) } }
    }

    @Test fun endedWithRecording() = eachLanguage(listOf(Device.PHONE)) { lang, device ->
        val state = ended(lang).copy(hasRecording = true, endedHere = false, chatMessages = null)
        shoot("live_ended_recording", lang, ThemeMode.DARK, device) { AtNow { LiveEndedScreen(state, onChannel = {}, onDone = {}) } }
    }

    private fun ended(lang: Lang) =
        LiveEndedState(title(lang), lengthSeconds = 2_538, picture = scenePicture(), peakViewers = 164, chatMessages = 87)

    /** Every state in dark on both devices and in light on the phone; [isLightOnTablet] adds light on the tablet. */
    private fun encoder(name: String, fontScale: Float = 1f, isLightOnTablet: Boolean = false, state: LiveEncoderState) =
        eachLanguage { lang, device ->
            val modes = if (device == Device.PHONE || isLightOnTablet) listOf(ThemeMode.DARK, ThemeMode.LIGHT) else listOf(ThemeMode.DARK)
            modes.forEach { mode ->
                shoot("live_encoder_$name", lang, mode, device) {
                    val named = if (state.step == EncoderStep.SETUP) state else state.copy(draft = LiveStreamDraft(title(lang)))
                    AtNow(fontScale) { LiveEncoderScreen(named, isEndAsked = false, EncoderActions()) }
                }
            }
        }

    private val ready = LiveEncoderState(
        step = EncoderStep.READY,
        ingest = LiveIngest("rtmps", "rtmps://live.alummahnow.net/app", LiveStreamKey("fixture-key"))
    )

    private val https = ready.copy(
        ingest = LiveIngest(LiveIngest.HTTPS_HLS, "https://live.example.test/ingest/s1", LiveStreamKey("fixture-key"))
    )

    @Test fun encoderSetup() = encoder("setup", state = LiveEncoderState())

    @Test fun encoderWaiting() = encoder("waiting", isLightOnTablet = true, state = ready)

    @Test fun encoderWaitingLargeFont() = encoder("waiting_large_font", fontScale = 2f, state = ready)

    @Test fun encoderHttps() = encoder("https", state = https)

    @Test fun encoderNext() = encoder("next", state = ready.copy(step = EncoderStep.ON_AIR))

    @Test fun encoderNextHttps() = encoder("next_https", state = https.copy(step = EncoderStep.ON_AIR))

    @Test fun encoderReceiving() = encoder("receiving", state = ready.copy(isReceiving = true))

    @Test fun encoderOnAir() =
        encoder(
            "onair",
            state = ready.copy(
                step = EncoderStep.ON_AIR,
                isReceiving = true,
                hasPicture = true,
                startedAtMs = NOW - 754_000,
                viewers = 128
            )
        )

    private companion object {
        const val NOW = 1_798_000_000_000L
    }
}

/** What the camera would see: a lantern in a niche. Drawn, so it is the same everywhere. */
@Composable
internal fun StudioScene(modifier: Modifier) = Canvas(modifier) { drawStudioScene() }

/** The same scene as the still the engine keeps of the preview. */
internal fun scenePicture(): ImageBitmap = ImageBitmap(1280, 720).also { picture ->
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(picture), Size(1280f, 720f)) {
        drawStudioScene()
    }
}

private fun DrawScope.drawStudioScene() {
    drawRect(Brush.radialGradient(listOf(Color(0xFFB98A4E), Color(0xFF6E5236), Color(0xFF45331F)), center, size.maxDimension * 0.6f))
    val width = minOf(size.width * 0.58f, size.height * 0.45f)
    val top = size.height * 0.16f
    val bottom = size.height * 0.72f
    val left = center.x - width / 2
    val niche = Path().apply {
        moveTo(left, bottom)
        lineTo(left, top + width * 0.6f)
        quadraticTo(left, top + width * 0.2f, center.x, top)
        quadraticTo(left + width, top + width * 0.2f, left + width, top + width * 0.6f)
        lineTo(left + width, bottom)
        close()
    }
    drawPath(niche, Brush.verticalGradient(listOf(Color(0xFF3E4A3C), Color(0xFF1C2B33)), top, bottom))
    drawPath(niche, Color(0xFFB5893E), style = Stroke(width * 0.03f))
    val lantern = Offset(center.x, top + (bottom - top) * 0.42f)
    val glow = width * 0.55f
    drawCircle(Brush.radialGradient(listOf(Color(0xCCFFE2A0), Color.Transparent), lantern, glow), glow, lantern)
    drawLine(Color(0xFFB5893E), Offset(center.x, top), Offset(center.x, lantern.y - width * 0.2f), width * 0.012f)
    val w = width * 0.14f
    val h = width * 0.24f
    val body = Path().apply {
        moveTo(lantern.x, lantern.y - h)
        lineTo(lantern.x + w * 0.7f, lantern.y - h * 0.6f)
        lineTo(lantern.x + w, lantern.y + h * 0.5f)
        lineTo(lantern.x, lantern.y + h)
        lineTo(lantern.x - w, lantern.y + h * 0.5f)
        lineTo(lantern.x - w * 0.7f, lantern.y - h * 0.6f)
        close()
    }
    drawPath(body, Color(0xFFFFD98A))
    drawPath(body, Color(0xFFB07A2C), style = Stroke(width * 0.02f))
    drawRect(
        Brush.verticalGradient(listOf(Color(0xFF6B4128), Color(0xFF3A2114)), bottom, size.height),
        Offset(0f, bottom),
        Size(
            size.width,
            size.height - bottom
        )
    )
}
