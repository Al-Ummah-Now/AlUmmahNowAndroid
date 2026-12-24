package net.alummahnow.admin.widgets

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Duration
import net.alummahnow.admin.SampleBoard
import net.alummahnow.admin.widgets.WidgetFixture.Lang
import net.alummahnow.admin.widgets.WidgetFixture.NOW
import net.alummahnow.admin.widgets.WidgetFixture.ZONE
import net.alummahnow.admin.widgets.WidgetFixture.everywhere
import net.alummahnow.admin.widgets.WidgetFixture.name
import net.alummahnow.core.bridge.admin.AdminPart
import net.alummahnow.core.bridge.admin.AdminWidgetSession
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.widgets.Place
import net.alummahnow.widgets.WidgetShots
import net.alummahnow.widgets.WidgetSize
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every widget in every size, language and theme, drawn from the RemoteViews the launcher gets. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdminWidgetScreenshotTest {
    private val places = mapOf(WidgetSize.SMALL to Place.SMALL, WidgetSize.MEDIUM to Place.MEDIUM, WidgetSize.LARGE to Place.LARGE)

    private class Shown(
        val kind: AdminWidgetKind,
        val size: WidgetSize,
        val snapshot: AdminWidgetSnapshot,
        val choice: AdminWidgetChoice = AdminWidgetChoice(),
        val place: Place? = null
    )

    private fun shoot(name: String, lang: Lang, dark: Boolean, wide: Float = SHEET, scale: Float = 1f, shown: List<Shown>) {
        val context = WidgetShots.context(lang.qualifier, dark, scale)
        val faces = AdminWidgetFaces(context.resources, NOW, if (lang == Lang.AR) "الأمة الآن" else "Al Ummah Now", ZONE)
        val widgets = shown.map { faces.face(it.kind, it.size, it.choice, it.snapshot) to (it.place ?: places.getValue(it.size)) }
        WidgetShots.sheet(context, dark, wide, widgets).captureRoboImage(name(name, lang, dark))
    }

    @Test
    fun everyKindAndSize() = everywhere { lang, dark ->
        AdminWidgetKind.entries.forEach { kind ->
            shoot(kind.name.lowercase(), lang, dark, shown = WidgetSize.entries.map { Shown(kind, it, WidgetFixture.snapshot(lang)) })
        }
    }

    @Test
    fun everyPreset() = everywhere { lang, dark ->
        val shown = AdminWidgetPreset.entries.flatMap { preset ->
            listOf(WidgetSize.SMALL, WidgetSize.MEDIUM).map {
                Shown(AdminWidgetKind.OVERVIEW, it, WidgetFixture.snapshot(lang), AdminWidgetChoice(preset = preset))
            }
        }
        shoot("presets", lang, dark, STATES, shown = shown)
    }

    @Test
    fun trouble() = everywhere { lang, dark ->
        val bad = WidgetFixture.snapshot(lang, SampleBoard.State.TROUBLE)
        val kinds = listOf(AdminWidgetKind.HEALTH, AdminWidgetKind.COSTS, AdminWidgetKind.JOBS, AdminWidgetKind.ATTENTION)
        shoot(
            "trouble",
            lang,
            dark,
            STATES,
            shown = kinds.flatMap {
                listOf(Shown(it, WidgetSize.SMALL, bad), Shown(it, WidgetSize.MEDIUM, bad))
            }
        )
        shoot("trouble_large", lang, dark, shown = (kinds.take(2) + AdminWidgetKind.OVERVIEW).map { Shown(it, WidgetSize.LARGE, bad) })
    }

    @Test
    fun quiet() = everywhere { lang, dark ->
        val quiet = WidgetFixture.snapshot(lang, SampleBoard.State.QUIET)
        val kinds = listOf(AdminWidgetKind.ATTENTION, AdminWidgetKind.LIVE, AdminWidgetKind.JOBS)
        shoot(
            "quiet",
            lang,
            dark,
            STATES,
            shown = kinds.flatMap {
                listOf(Shown(it, WidgetSize.SMALL, quiet), Shown(it, WidgetSize.MEDIUM, quiet))
            }
        )
    }

    @Test
    fun whatIsTheMatter() = everywhere { lang, dark ->
        val figures = WidgetFixture.figures(lang)
        val usual = WidgetFixture.snapshot(figures)
        val states = listOf(
            AdminWidgetSnapshot(session = AdminWidgetSession.SIGNED_OUT) to AdminWidgetKind.OVERVIEW,
            AdminWidgetSnapshot(session = AdminWidgetSession.NOT_STAFF) to AdminWidgetKind.OVERVIEW,
            AdminWidgetSnapshot(session = AdminWidgetSession.PASSKEY) to AdminWidgetKind.OVERVIEW,
            AdminWidgetSnapshot(session = AdminWidgetSession.SIGNED_IN) to AdminWidgetKind.VIEWS,
            AdminWidgetSnapshot(session = AdminWidgetSession.SIGNED_IN, problem = WidgetProblem.OFFLINE) to AdminWidgetKind.USERS,
            AdminWidgetSnapshot(session = AdminWidgetSession.SIGNED_IN, problem = WidgetProblem.FAILED) to AdminWidgetKind.USERS,
            usual.copy(problem = WidgetProblem.OFFLINE) to AdminWidgetKind.VIEWS,
            usual.copy(problem = WidgetProblem.FAILED) to AdminWidgetKind.VIEWS,
            WidgetFixture.snapshot(figures.copy(asOf = NOW.minus(Duration.ofHours(25)))) to AdminWidgetKind.VIEWS,
            WidgetFixture.snapshot(figures.copy(costs = AdminPart.Forbidden)) to AdminWidgetKind.COSTS,
            WidgetFixture.snapshot(figures.copy(costs = AdminPart.Unavailable)) to AdminWidgetKind.COSTS
        )
        val shown = states.flatMap { (snapshot, kind) -> listOf(WidgetSize.SMALL, WidgetSize.MEDIUM).map { Shown(kind, it, snapshot) } }
        shoot("states", lang, dark, STATES, shown = shown)
    }

    @Test
    fun largeText() = Lang.entries.forEach { lang ->
        val shown = AdminWidgetKind.entries.map { Shown(it, WidgetSize.SMALL, WidgetFixture.snapshot(lang)) } + listOf(
            AdminWidgetKind.OVERVIEW to WidgetSize.MEDIUM,
            AdminWidgetKind.VISITS to WidgetSize.MEDIUM,
            AdminWidgetKind.CLOUD to WidgetSize.MEDIUM,
            AdminWidgetKind.OVERVIEW to WidgetSize.LARGE,
            AdminWidgetKind.HEALTH to WidgetSize.LARGE,
            AdminWidgetKind.VIEWS to WidgetSize.LARGE
        ).map { (kind, size) -> Shown(kind, size, WidgetFixture.snapshot(lang)) }
        shoot("large_text", lang, true, scale = 2f, shown = shown)
    }

    @Test
    fun tinyAndTablet() = Lang.entries.forEach { lang ->
        val held = WidgetFixture.snapshot(lang)
        val shown = listOf(
            Triple(AdminWidgetKind.OVERVIEW, WidgetSize.SMALL, Place.NARROW),
            Triple(AdminWidgetKind.COSTS, WidgetSize.SMALL, Place.NARROW),
            Triple(AdminWidgetKind.HEALTH, WidgetSize.SMALL, Place.NARROW),
            Triple(AdminWidgetKind.VIEWS, WidgetSize.MEDIUM, Place.FLAT),
            Triple(AdminWidgetKind.ATTENTION, WidgetSize.MEDIUM, Place.FLAT),
            Triple(AdminWidgetKind.OVERVIEW, WidgetSize.LARGE, Place.WIDE),
            Triple(AdminWidgetKind.VIEWS, WidgetSize.LARGE, Place.WIDE)
        ).map { (kind, size, place) -> Shown(kind, size, held, place = place) }
        shoot("tiny_and_tablet", lang, true, TABLET, shown = shown)
    }

    /** The cells of a taller phone, such as a Pixel: the spare room is used, not left empty. */
    @Test
    fun tallerPhone() = Lang.entries.forEach { lang ->
        val shown = listOf(WidgetSize.SMALL to Place.TALL_SMALL, WidgetSize.MEDIUM to Place.TALL_MEDIUM).flatMap { (size, place) ->
            AdminWidgetKind.entries.map { Shown(it, size, WidgetFixture.snapshot(lang), place = place) }
        }
        shoot("taller_phone", lang, true, SHEET + 8f, shown = shown)
    }

    /** The picker's pictures before Android 15 (`previewImage`): `scripts/widget-previews.py` copies them to `res/`. */
    @Test
    fun pickerPictures() = everywhere { lang, dark ->
        val context = WidgetShots.context(lang.qualifier, dark)
        val faces = AdminWidgetFaces(context.resources, NOW, "", ZONE)
        val sample = AdminWidgetSample.snapshot(context.resources, NOW)
        AdminWidgetKind.entries.forEach { kind ->
            val size = kind.usual
            val face = faces.face(kind, kind.sizeFor(size.width, size.height), AdminWidgetChoice(), sample)
            WidgetShots.picture(WidgetShots.view(context, face, size.width, size.height))
                .captureRoboImage(name("picker/${kind.name.lowercase()}", lang, dark))
        }
    }

    private companion object {
        const val SHEET = 384f
        const val STATES = 568f
        const val TABLET = 512f
    }
}
