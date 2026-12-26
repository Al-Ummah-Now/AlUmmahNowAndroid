package net.alummahnow.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import java.util.Locale
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.model.RailKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PlayerLogicTest {
    private val ar = Locale.forLanguageTag("ar")

    @Test fun `double tap seeks back on the physical left and forward on the physical right`() {
        assertEquals(-10_000L, SeekGestures.doubleTapDelta(10f, 300f))
        assertEquals(10_000L, SeekGestures.doubleTapDelta(290f, 300f))
        assertEquals(0L, SeekGestures.doubleTapDelta(100f, 300f))
        assertEquals(0L, SeekGestures.doubleTapDelta(200f, 300f))
        assertEquals(0L, SeekGestures.doubleTapDelta(1f, 0f))
    }

    @Test fun `seek target is clamped to the media`() {
        assertEquals(0L, SeekGestures.clampedTarget(3_000, -10_000, 60_000))
        assertEquals(60_000L, SeekGestures.clampedTarget(55_000, 10_000, 60_000))
        assertEquals(20_000L, SeekGestures.clampedTarget(10_000, 10_000, C.TIME_UNSET))
    }

    private fun video(height: Int) = Format.Builder().setSampleMimeType(
        MimeTypes.VIDEO_H264
    ).setHeight(height).setWidth(height * 16 / 9).build()
    private fun text(
        lang: String,
        label: String
    ) = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(lang).setLabel(label).build()

    private val tracks = Tracks(
        ImmutableList.of(
            Tracks.Group(
                TrackGroup(video(240), video(360), video(360)),
                true,
                intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED, C.FORMAT_HANDLED),
                booleanArrayOf(false, true, false)
            ),
            Tracks.Group(TrackGroup("en", text("en", "English")), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
            Tracks.Group(TrackGroup("ar", text("ar", "العربية")), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false))
        )
    )

    @Test fun `qualities are Auto then distinct heights high to low, and overrides round-trip`() {
        val options = TrackOptions.qualities(tracks)
        assertEquals(listOf(null, 360, 240), options.map { it.height })
        val base = TrackSelectionParameters.DEFAULT
        assertTrue(TrackOptions.selectedQuality(base, tracks).isAuto)

        val forced = TrackOptions.applyQuality(base, tracks, options[2])
        assertEquals(240, TrackOptions.selectedQuality(forced, tracks).height)
        assertTrue(TrackOptions.selectedQuality(TrackOptions.applyQuality(forced, tracks, options[0]), tracks).isAuto)
    }

    @Test fun `subtitles offer Off plus each language and toggle the text track type`() {
        val options = TrackOptions.subtitles(tracks)
        assertEquals(listOf(null, "en", "ar"), options.map { it.language })
        assertEquals("en", TrackOptions.selectedSubtitle(TrackSelectionParameters.DEFAULT, tracks).language)

        val off = TrackOptions.applySubtitle(TrackSelectionParameters.DEFAULT, tracks, options[0])
        assertTrue(C.TRACK_TYPE_TEXT in off.disabledTrackTypes)
        assertEquals(null, TrackOptions.selectedSubtitle(off, tracks).language)

        val arabic = TrackOptions.applySubtitle(off, tracks, options[2])
        assertFalse(C.TRACK_TYPE_TEXT in arabic.disabledTrackTypes)
        assertEquals(listOf("ar"), arabic.preferredTextLanguages)
    }

    @Test fun `the captions button turns them off and brings the last ones back`() {
        val (off, english, arabic) = TrackOptions.subtitles(tracks)
        val shown = TrackSelectionParameters.DEFAULT
        val hidden = TrackOptions.toggleSubtitle(shown, tracks, last = english)
        assertEquals(off, TrackOptions.selectedSubtitle(hidden, tracks))
        assertEquals(TrackOptions.applySubtitle(hidden, tracks, arabic), TrackOptions.toggleSubtitle(hidden, tracks, last = arabic))
        // Nothing chosen yet, or a choice this video does not have: its first captions.
        val first = TrackOptions.applySubtitle(hidden, tracks, english)
        assertEquals(first, TrackOptions.toggleSubtitle(hidden, tracks, last = null))
        assertEquals(first, TrackOptions.toggleSubtitle(hidden, tracks, last = SubtitleOption("fr", "Français")))
        assertEquals(hidden, TrackOptions.toggleSubtitle(hidden, Tracks.EMPTY, last = arabic))
    }

    @Test fun `a language's own and automatic captions are both offered and each can be chosen`() {
        val own = TrackGroup("en", text("en", "English"))
        val automatic = TrackGroup("en-machine", text("en", "English (auto-translated)"))
        val both = Tracks(
            ImmutableList.of(
                Tracks.Group(own, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)),
                Tracks.Group(automatic, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false))
            )
        )
        val options = TrackOptions.subtitles(both)
        assertEquals(listOf(null, "English", "English (auto-translated)"), options.map { it.label })
        assertEquals(options[1], TrackOptions.selectedSubtitle(TrackSelectionParameters.DEFAULT, both))

        val machine = TrackOptions.applySubtitle(TrackSelectionParameters.DEFAULT, both, options[2])
        assertEquals(listOf(0), machine.overrides[automatic]?.trackIndices)
        val back = TrackOptions.applySubtitle(machine, both, options[1])
        assertEquals(setOf(own), back.overrides.keys)
        assertTrue(TrackOptions.applySubtitle(back, both, options[0]).overrides.isEmpty())
    }

    @Test fun `playable media item carries HLS, VTT subtitles and localized metadata`() {
        val item = MediaItems.playable(detail("v1"), ar)
        assertEquals("v1", item.mediaId)
        assertEquals(MimeTypes.APPLICATION_M3U8, item.localConfiguration!!.mimeType)
        val subs = item.localConfiguration!!.subtitleConfigurations
        assertEquals(listOf("en", "ar"), subs.map { it.language })
        assertEquals(C.SELECTION_FLAG_DEFAULT, subs[0].selectionFlags)
        assertEquals("مرئي v1", item.mediaMetadata.title.toString())
        assertEquals(75_000L, item.mediaMetadata.durationMs)
    }

    @Test fun `caption tracks are named in the app's language and only the API's first default starts on`() {
        val video = detail("v2").let { d ->
            d.copy(
                subtitles =
                d.subtitles.map { it.copy(isDefault = true) } + d.subtitles.first().copy(language = "fr", hasQuranText = true)
            )
        }
        val subs = MediaItems.playable(video, ar).localConfiguration!!.subtitleConfigurations
        assertEquals(listOf("الإنجليزية", "العربية", "الفرنسية"), subs.map { it.label })
        assertEquals(listOf(C.SELECTION_FLAG_DEFAULT, 0, 0), subs.map { it.selectionFlags })
        assertEquals(listOf(0, 1, 2), subs.map { MediaItems.captionIndex(it.id) })
        assertEquals(listOf(false, false, true), subs.map { MediaItems.hasQuranText(it.id) })
        // A merged source prefixes its groups' ids: the track is still recognised.
        assertTrue(MediaItems.hasQuranText("1:${subs[2].id}"))
    }

    @Test fun `audio tracks are offered only when the stream has several`() {
        fun audio(language: String) = Tracks.Group(
            TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(language).setLabel(language).build()),
            false,
            intArrayOf(C.FORMAT_HANDLED),
            booleanArrayOf(language == "ar")
        )
        val two = Tracks(ImmutableList.of(audio("ar"), audio("en")))
        val options = TrackOptions.audios(two)
        assertEquals(listOf("ar", "en"), options.map { it.language })
        assertEquals(0, TrackOptions.selectedAudio(two))
        val english = TrackOptions.applyAudio(TrackSelectionParameters.DEFAULT, two, options[1])
        assertEquals(setOf(two.groups[1].mediaTrackGroup), english.overrides.keys)
        assertTrue(TrackOptions.audios(Tracks(ImmutableList.of(audio("ar")))).isEmpty())
    }

    @Test fun `speeds run from a quarter to double in quarter steps`() {
        assertEquals(listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f), PlaybackSpeeds)
    }

    @Test fun `browse tree lists one folder per rail then the rail's videos`() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val tree = BrowseTree(FakeCatalog(), "Root") { ctx.getString(BrowseTree.titleRes(it)) }
        assertTrue(tree.root().mediaMetadata.isBrowsable == true)

        val folders = tree.children(BrowseTree.ROOT_ID, Locale.ENGLISH)
        assertEquals(listOf("aun:rail:TRENDING", "aun:rail:RECENT"), folders.map { it.mediaId })
        assertEquals("Trending", folders[0].mediaMetadata.title.toString())

        val videos = tree.children(BrowseTree.FOLDER_PREFIX + RailKind.TRENDING.name, Locale.ENGLISH)
        assertEquals(listOf("t1", "t2"), videos.map { it.mediaId })
        assertTrue(videos.all { it.mediaMetadata.isPlayable == true && it.localConfiguration == null })
        assertEquals(emptyList<Any>(), tree.children("aun:rail:NOPE", Locale.ENGLISH))
    }

    @Test fun `only our own package may pass prebuilt media items`() {
        assertTrue(acceptsPrebuiltItems("net.alummahnow.app", "net.alummahnow.app"))
        assertFalse(acceptsPrebuiltItems("com.google.android.projection.gearhead", "net.alummahnow.app"))
        assertFalse(acceptsPrebuiltItems("com.example.other", "net.alummahnow.app"))
    }
}
