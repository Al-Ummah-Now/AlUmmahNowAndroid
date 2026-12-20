package net.alummahnow.core.bridge.studio

import net.alummahnow.core.AunException
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.core.mapCoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one title cap (AlUmmahNow#2628): 1,000 characters (code points) per language, refused above it, never cut. */
class VideoTitleTest {
    @Test fun `the cap is the web's`() {
        assertEquals(1000, VideoTitle.MAX)
        assertEquals("title_too_long", VideoTitle.TOO_LONG)
    }

    @Test fun `101 and up to 1000 characters are fine, 1001 is over`() {
        assertFalse(VideoTitle.tooLong("x".repeat(101)))
        assertFalse(VideoTitle.tooLong("x".repeat(1000)))
        assertTrue(VideoTitle.tooLong("x".repeat(1001)))
        assertFalse(VideoTitle.tooLong(null))
    }

    @Test fun `a long Arabic title counts its letters and marks`() {
        val words = "خطبة الجمعة: الصبرُ عند الصدمة الأولى، "
        val title = words.repeat(1000 / words.length) // under 1000, far over the old 100
        assertTrue(VideoTitle.length(title) > 100)
        assertFalse(VideoTitle.tooLong(title))
        assertTrue(VideoTitle.tooLong(title + "ب".repeat(1001 - VideoTitle.length(title))))
    }

    @Test fun `an emoji is one character, as the server counts`() {
        val emoji = "🌙".repeat(1000) // 2,000 UTF-16 units
        assertEquals(1000, VideoTitle.length(emoji))
        assertFalse(VideoTitle.tooLong(emoji))
        assertTrue(VideoTitle.tooLong(emoji + "🌙"))
    }

    @Test fun `the API's title_too_long becomes its own error`() {
        assertTrue(mapCoreError(AunException.InvalidInput("title_too_long", "This title is too long.")) is StudioError.TitleTooLong)
        assertTrue(mapCoreError(AunException.InvalidInput(null, "title_too_long")) is StudioError.TitleTooLong)
        assertTrue(mapCoreError(AunException.Http(400u, "title_too_long", "")) is StudioError.TitleTooLong)
        assertTrue(mapCoreError(AunException.InvalidInput("invalid_request", "bad")) is StudioError.Invalid)
        assertTrue(mapCoreError(AunException.Http(400u, "invalid_request", "bad")) is StudioError.Invalid)
    }

    @Test fun `a failed upload says when its title was too long`() {
        fun item(phase: UploadPhase, error: String?) = UploadItem("e1", "t", phase, 0, 1, null, error)
        assertTrue(item(UploadPhase.FAILED, "invalid: title_too_long").isTitleTooLong)
        assertFalse(item(UploadPhase.FAILED, "network").isTitleTooLong)
        assertFalse(item(UploadPhase.UPLOADING, "title_too_long").isTitleTooLong)
    }
}
