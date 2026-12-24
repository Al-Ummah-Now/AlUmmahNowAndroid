package net.alummahnow.admin

import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import net.alummahnow.admin.board.BoardFigure
import net.alummahnow.admin.board.BoardPage
import net.alummahnow.admin.board.BoardSection
import net.alummahnow.admin.board.BoardShell
import net.alummahnow.admin.board.BoardState
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every page of the Admin app with sample data, in English and Arabic. Goldens are recorded on Linux. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BoardScreenshotTest {
    private val now = Instant.parse("2026-12-24T12:00:00Z")
    private val admin = StaffProfile("u-1", "Amina", listOf("super_admin"))
    private val reviewer = StaffProfile("u-2", "Omar", listOf("content_reviewer"), listOf("review:decide"))

    private fun shoot(
        name: String,
        window: String = PHONE,
        sample: SampleBoard.State = SampleBoard.State.USUAL,
        profile: StaffProfile = admin,
        modes: List<ThemeMode> = listOf(ThemeMode.DARK),
        at: BoardState.() -> Unit
    ) {
        for (arabic in listOf(false, true)) {
            for (mode in modes) {
                RuntimeEnvironment.setQualifiers("${if (arabic) "ar-ldrtl" else "en-ldltr"}-$window")
                Settings.Global.putFloat(
                    RuntimeEnvironment.getApplication().contentResolver,
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    0f
                )
                val state = BoardState(SampleBoard(arabic, now, sample).board(), profile).apply(at)
                val file = "board_${name}_${if (arabic) "ar" else "en"}_${mode.name.lowercase()}"
                captureRoboImage("src/test/screenshots/$file.png") {
                    AunTheme(mode = mode) { BoardShell(state, onDeviceSettings = {}) }
                }
            }
        }
    }

    private val both = listOf(ThemeMode.DARK, ThemeMode.LIGHT)

    @Test fun overview() = shoot("overview", modes = both) {}

    @Test fun `overview when all is well`() = shoot("overview_quiet", sample = SampleBoard.State.QUIET) {}

    /** On a phone's first screen: what is broken over what waits. */
    @Test fun `overview in trouble`() = shoot("overview_trouble", modes = both, sample = SampleBoard.State.TROUBLE) {}

    @Test fun `overview in trouble, in full`() = shoot("overview_trouble_long", LONG, SampleBoard.State.TROUBLE) {}

    @Test fun decisions() = shoot("decisions", modes = both) { go(BoardSection.DECISIONS) }

    @Test fun `a check that is off says so`() = shoot("check_off") {
        go(BoardSection.DECISIONS)
        kind = AdminDecision.Kind.VIDEOS
    }

    @Test fun `one report`() = shoot("decision") {
        go(BoardSection.DECISIONS)
        show(BoardPage.Decision("d-report-1"))
    }

    @Test fun `a reviewer sees the review queues only`() = shoot("reviewer", profile = reviewer) {}

    @Test fun errors() = shoot("errors") { go(BoardSection.ERRORS) }

    @Test fun `one error`() = shoot("error") {
        go(BoardSection.ERRORS)
        show(BoardPage.Cause("c-1"))
    }

    @Test fun `one job`() = shoot("job") {
        go(BoardSection.ERRORS)
        show(BoardPage.Job("j-1"))
    }

    @Test fun `live now`() = shoot("live") { show(BoardPage.Live) }

    @Test fun people() = shoot("people") { go(BoardSection.PEOPLE) }

    @Test fun `one person`() = shoot("person") {
        go(BoardSection.PEOPLE)
        show(BoardPage.Person("p-2"))
    }

    @Test fun `one channel`() = shoot("channel") {
        go(BoardSection.PEOPLE)
        show(BoardPage.Channel("ch-1"))
    }

    @Test fun figures() {
        for (figure in BoardFigure.entries) shoot("figures_${figure.name.lowercase()}", TALL) { open(figure) }
    }

    @Test fun `the parts of the site`() = shoot("site", sample = SampleBoard.State.TROUBLE) { show(BoardPage.Site) }

    @Test fun settings() = shoot("settings") { show(BoardPage.Settings) }

    @Test fun checks() = shoot("checks") { show(BoardPage.Checks) }

    @Test fun alerts() = shoot("alerts") { show(BoardPage.Alerts) }

    @Test fun `overview on a tablet`() = shoot("tablet_overview", TABLET) {}

    @Test fun `decisions on a tablet`() = shoot("tablet_decisions", TABLET) { go(BoardSection.DECISIONS) }

    private companion object {
        const val PHONE = "w411dp-h891dp-port-xxhdpi"

        /** The same phone with room for the whole page. */
        const val LONG = "w411dp-h2300dp-port-xhdpi"
        const val TALL = "w411dp-h1400dp-port-xhdpi"
        const val TABLET = "w1280dp-h800dp-land-xhdpi"
    }
}
