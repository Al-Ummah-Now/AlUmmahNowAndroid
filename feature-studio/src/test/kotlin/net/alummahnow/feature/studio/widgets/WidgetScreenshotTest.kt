package net.alummahnow.feature.studio.widgets

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.studio.widgets.ChannelDays
import net.alummahnow.core.bridge.studio.widgets.ChannelSnapshot
import net.alummahnow.core.bridge.studio.widgets.WidgetLive
import net.alummahnow.core.bridge.studio.widgets.WidgetPart
import net.alummahnow.core.bridge.studio.widgets.WidgetPeriod
import net.alummahnow.core.bridge.studio.widgets.WidgetProblem
import net.alummahnow.core.bridge.studio.widgets.WidgetSession
import net.alummahnow.core.bridge.studio.widgets.WidgetSnapshot
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.widgets.WidgetFixture.NOW
import net.alummahnow.feature.studio.widgets.WidgetFixture.ZONE
import net.alummahnow.feature.studio.widgets.WidgetFixture.with
import net.alummahnow.widgets.Place
import net.alummahnow.widgets.WidgetShots
import net.alummahnow.widgets.WidgetSize
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every widget in every size, language and theme, drawn from the RemoteViews the launcher gets. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetScreenshotTest {
    private fun everywhere(test: (Lang, Boolean) -> Unit) = Lang.entries.forEach { lang -> listOf(true, false).forEach { test(lang, it) } }

    private fun name(name: String, lang: Lang, dark: Boolean) =
        "src/test/screenshots/widgets/${name}_${lang.name.lowercase()}_${if (dark) "dark" else "light"}.png"

    private val places = mapOf(WidgetSize.SMALL to Place.SMALL, WidgetSize.MEDIUM to Place.MEDIUM, WidgetSize.LARGE to Place.LARGE)

    @Test
    fun everyKindAndSize() = everywhere { lang, dark ->
        val context = WidgetShots.context(lang.qualifier, dark)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        WidgetKind.entries.forEach { kind ->
            val widgets = WidgetSize.entries.filter { it in kind.smallest..kind.largest }.map { size ->
                faces.face(kind, size, WidgetChoice(), WidgetFixture.one()) to places.getValue(size)
            }
            WidgetShots.sheet(context, dark, SHEET, widgets).captureRoboImage(name(kind.name.lowercase(), lang, dark))
        }
    }

    @Test
    fun eachWithItsOwnChannel() = everywhere { lang, dark ->
        val context = WidgetShots.context(lang.qualifier, dark)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val journeys = WidgetChoice(WidgetFixture.JOURNEYS, WidgetPeriod.DAYS_7)
        val snapshot = WidgetFixture.two().with(WidgetFixture.JOURNEYS) { it.copy(live = WidgetFixture.part(WidgetFixture.onAir)) }
        val widgets = listOf(
            Triple(WidgetKind.SUBSCRIBERS, WidgetSize.SMALL, WidgetChoice()),
            Triple(WidgetKind.SUBSCRIBERS, WidgetSize.SMALL, journeys),
            Triple(WidgetKind.CHANNEL, WidgetSize.SMALL, journeys),
            Triple(WidgetKind.LIVE, WidgetSize.SMALL, journeys),
            Triple(WidgetKind.VIEWS, WidgetSize.MEDIUM, WidgetChoice(period = WidgetPeriod.DAYS_90)),
            Triple(WidgetKind.VIEWS, WidgetSize.MEDIUM, journeys),
            Triple(WidgetKind.LIVE, WidgetSize.MEDIUM, journeys),
            Triple(WidgetKind.CHANNEL, WidgetSize.MEDIUM, journeys)
        ).map { (kind, size, choice) -> faces.face(kind, size, choice, snapshot) to places.getValue(size) }
        WidgetShots.sheet(context, dark, SHEET, widgets).captureRoboImage(name("two_channels", lang, dark))
    }

    @Test
    fun whatIsTheMatter() = everywhere { lang, dark ->
        val context = WidgetShots.context(lang.qualifier, dark)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val old = NOW.minusSeconds(26 * 3_600)
        val two = WidgetFixture.two()
        val states = listOf(
            WidgetSnapshot(session = WidgetSession.SIGNED_OUT) to WidgetKind.VIEWS,
            WidgetSnapshot(session = WidgetSession.SIGNED_IN) to WidgetKind.VIEWS,
            two.with { it.copy(numbers = it.numbers.copy(at = old.toEpochMilli(), problem = WidgetProblem.OFFLINE)) } to WidgetKind.VIEWS,
            two.with { ChannelSnapshot(numbers = WidgetPart(problem = WidgetProblem.OFFLINE)) } to WidgetKind.SUBSCRIBERS,
            two.with { ChannelSnapshot(numbers = WidgetPart(problem = WidgetProblem.FAILED)) } to WidgetKind.WATCH_TIME,
            two.copy(channels = two.channels!!.map { it.copy(seesAnalytics = false) }) to WidgetKind.CHANNEL,
            two.with { it.copy(numbers = WidgetFixture.part(ChannelDays(WidgetFixture.days(180, 0.0), 0, 0, 0))) } to WidgetKind.VIEWS,
            two.with { it.copy(live = WidgetFixture.part(WidgetLive())) } to WidgetKind.LIVE
        ).map { (snapshot, kind) -> Triple(snapshot, kind, WidgetChoice()) } + Triple(two, WidgetKind.VIEWS, WidgetChoice("removed"))
        val widgets = states.flatMap { (snapshot, kind, choice) ->
            listOf(WidgetSize.SMALL, WidgetSize.MEDIUM).map { faces.face(kind, it, choice, snapshot) to places.getValue(it) }
        }
        WidgetShots.sheet(context, dark, STATES, widgets).captureRoboImage(name("states", lang, dark))
    }

    @Test
    fun largeText() = Lang.entries.forEach { lang ->
        val context = WidgetShots.context(lang.qualifier, dark = true, fontScale = 2f)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val widgets = listOf(
            WidgetKind.CHANNEL to WidgetSize.SMALL,
            WidgetKind.VIEWS to WidgetSize.SMALL,
            WidgetKind.CHANNEL to WidgetSize.MEDIUM,
            WidgetKind.TOP to WidgetSize.MEDIUM,
            WidgetKind.CHANNEL to WidgetSize.LARGE,
            WidgetKind.LATEST to WidgetSize.LARGE,
            WidgetKind.AUDIENCE to WidgetSize.LARGE
        ).map { (kind, size) -> faces.face(kind, size, WidgetChoice(), WidgetFixture.two()) to places.getValue(size) }
        WidgetShots.sheet(context, true, SHEET, widgets).captureRoboImage(name("large_text", lang, true))
    }

    @Test
    fun tinyAndTablet() = Lang.entries.forEach { lang ->
        val context = WidgetShots.context(lang.qualifier, dark = true)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val widgets = listOf(
            Triple(WidgetKind.VIEWS, WidgetSize.SMALL, Place.NARROW),
            Triple(WidgetKind.CHANNEL, WidgetSize.SMALL, Place.NARROW),
            Triple(WidgetKind.LIVE, WidgetSize.SMALL, Place.NARROW),
            Triple(WidgetKind.VIEWS, WidgetSize.MEDIUM, Place.FLAT),
            Triple(WidgetKind.LATEST, WidgetSize.MEDIUM, Place.FLAT),
            Triple(WidgetKind.CHANNEL, WidgetSize.LARGE, Place.WIDE),
            Triple(WidgetKind.LATEST, WidgetSize.LARGE, Place.WIDE)
        ).map { (kind, size, place) -> faces.face(kind, size, WidgetChoice(), WidgetFixture.two()) to place }
        WidgetShots.sheet(context, true, TABLET, widgets).captureRoboImage(name("tiny_and_tablet", lang, true))
    }

    /** The cells of a taller phone, such as a Pixel: the spare room is used, not left empty. */
    @Test
    fun tallerPhone() = Lang.entries.forEach { lang ->
        val context = WidgetShots.context(lang.qualifier, dark = true)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val places = mapOf(WidgetSize.SMALL to Place.TALL_SMALL, WidgetSize.MEDIUM to Place.TALL_MEDIUM)
        val widgets = places.flatMap { (size, place) ->
            WidgetKind.entries.filter { size in it.smallest..it.largest }.map { kind ->
                faces.face(kind, size, WidgetChoice(), WidgetFixture.two()) to place
            }
        }
        WidgetShots.sheet(context, true, SHEET + 8f, widgets).captureRoboImage(name("taller_phone", lang, true))
    }

    /** The picker's pictures before Android 15 (`previewImage`): `scripts/widget-previews.py` copies them to `res/`. */
    @Test
    fun pickerPictures() = everywhere { lang, dark ->
        val context = WidgetShots.context(lang.qualifier, dark)
        val faces = WidgetFaces(context.resources, NOW, ZONE)
        val sample = WidgetSample.snapshot(context.resources, NOW, ZONE)
        WidgetKind.entries.forEach { kind ->
            val size = kind.usual
            val face = faces.face(kind, kind.sizeFor(size.width, size.height), WidgetChoice(), sample)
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
