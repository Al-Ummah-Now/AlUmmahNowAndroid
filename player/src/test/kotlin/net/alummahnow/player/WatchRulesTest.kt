package net.alummahnow.player

import net.alummahnow.core.bridge.model.CaptionNote
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.SubtitleTrack
import net.alummahnow.core.bridge.model.VideoSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The website's player rules, ported: resume, up next, touch, caption names and the caption download link. */
class WatchRulesTest {
    @After fun reset() = WatchedThisSession.clear()

    @Test fun `resume is offered only meaningfully into an unfinished long video`() {
        assertEquals(300.0, ResumeRules.resumePosition(300.0, 2_700.0)!!, 0.0)
        assertNull("too early", ResumeRules.resumePosition(9.0, 2_700.0))
        assertNull("essentially watched", ResumeRules.resumePosition(2_600.0, 2_700.0))
        assertNull("in the last seconds", ResumeRules.resumePosition(95.0, 100.0))
        assertNull("finished", ResumeRules.resumePosition(300.0, 2_700.0, completed = true))
        assertNull("live", ResumeRules.resumePosition(300.0, 2_700.0, isLive = true))
        assertNull("a Short", ResumeRules.resumePosition(30.0, 60.0, isShort = true))
        assertNull("never watched", ResumeRules.resumePosition(null, 2_700.0))
        assertNull("no duration", ResumeRules.resumePosition(300.0, 0.0))
    }

    @Test fun `only real playback counts towards a resume point`() {
        assertEquals(0.25, ResumeRules.playbackStep(10.0, 10.25), 1e-9)
        assertEquals("a seek forward", 0.0, ResumeRules.playbackStep(10.0, 40.0), 0.0)
        assertEquals("a rewind", 0.0, ResumeRules.playbackStep(40.0, 10.0), 0.0)
        assertEquals("the first read", 0.0, ResumeRules.playbackStep(null, 10.0), 0.0)
        assertFalse(ResumeRules.hasWatchedEnough(9.9))
        assertTrue(ResumeRules.hasWatchedEnough(10.0))
    }

    @Test fun `Start from beginning stays until playback is well past the resume point or back at the start`() {
        assertTrue(ResumeRules.startOverStillRelevant(300.0, 300.0))
        assertTrue(ResumeRules.startOverStillRelevant(300.0, 329.0))
        assertFalse(ResumeRules.startOverStillRelevant(300.0, 330.0))
        assertFalse(ResumeRules.startOverStillRelevant(300.0, 0.5))
    }

    private fun v(id: String, short: Boolean = false, series: Boolean = false) =
        VideoSummary(id, LocalizedText(id), null, 60, 0, null, null, null, null, isShortFormat = short, seriesNext = series)

    @Test fun `up next is the series' next video, else the first unwatched one of the same format`() {
        val related = listOf(v("short", short = true), v("seen"), v("fresh"), v("lesson-2", series = true))
        val series = UpNext.pick("lesson-1", false, related, emptyList())
        assertEquals("lesson-2", series.next?.id)
        assertEquals(listOf("lesson-2", "short", "seen", "fresh"), series.ordered.map { it.id })

        val plain = UpNext.pick("now", false, related.dropLast(1), listOf("seen"))
        assertEquals("fresh", plain.next?.id)
        assertEquals("short", UpNext.pick("a-short", true, related.dropLast(1), emptyList()).next?.id)
        assertNull(UpNext.pick("now", false, listOf(v("now"), v("s", short = true)), emptyList()).next)
    }

    @Test fun `the session remembers the videos watched, newest last`() {
        WatchedThisSession.record("a")
        WatchedThisSession.record("b")
        WatchedThisSession.record("a")
        assertEquals(listOf("b", "a"), WatchedThisSession.ids())
    }

    @Test fun `a long press steps the speed and wraps, a swipe sets the volume`() {
        assertEquals(1.25f, TouchRules.nextLongPressSpeed(1f))
        assertEquals(0.5f, TouchRules.nextLongPressSpeed(2f))
        assertEquals("a speed not in the cycle starts it", 0.5f, TouchRules.nextLongPressSpeed(0.25f))
        assertEquals(0.75f, TouchRules.volumeAfterSwipe(0.5f, 50f))
        assertEquals(1f, TouchRules.volumeAfterSwipe(0.9f, 400f))
        assertEquals(0f, TouchRules.volumeAfterSwipe(0.1f, -400f))
    }

    @Test fun `double tap in the middle third is play or pause, not a seek`() {
        assertEquals(0L, SeekGestures.doubleTapDelta(150f, 300f))
    }

    @Test fun `the caption download link is the API track's download form`() {
        assertEquals(
            "https://api.example/api/videos/v1/subtitles/en/download",
            captionDownloadUrl("https://api.example/api/videos/v1/subtitles/en")
        )
        assertEquals(
            "https://api.example/api/v1/videos/v1/subtitles/en/download?track=machine",
            captionDownloadUrl("https://api.example/api/v1/videos/v1/subtitles/en?track=machine&x=1")
        )
        assertNull(captionDownloadUrl("https://cdn.example/v1/en.vtt"))
        assertNull(captionDownloadUrl("http://api.example/api/videos/v1/subtitles/en"))
    }

    private fun track(language: String, note: CaptionNote? = null, localized: Map<String, String> = emptyMap()) =
        SubtitleTrack(language, "label-$language", "https://x/$language", isDefault = false, note = note, labelLocalized = localized)

    @Test fun `caption names follow the app's language and mark machine tracks`() {
        assertEquals("English", CaptionLabels.label(track("en"), "en"))
        assertEquals("الإنجليزية", CaptionLabels.label(track("en"), "ar"))
        assertEquals("English (auto-translated)", CaptionLabels.label(track("en", CaptionNote.AUTO_TRANSLATED), "en"))
        assertEquals("العربية (تفريغ آلي)", CaptionLabels.label(track("ar", CaptionNote.AUTO_GENERATED), "ar"))
        val swahili =
            track("sw", CaptionNote.AUTO_TRANSLATED, mapOf("en" to "Swahili (auto-translated)", "ar" to "السواحيلية (ترجمة آلية)"))
        assertEquals("السواحيلية (ترجمة آلية)", CaptionLabels.label(swahili, "ar"))
        assertEquals("label-sw", CaptionLabels.label(track("sw"), "en"))
    }
}
