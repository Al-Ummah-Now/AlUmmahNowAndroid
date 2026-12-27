package net.alummahnow.player

import android.content.Context
import android.graphics.Typeface
import android.graphics.text.PositionedGlyphs
import android.graphics.text.TextRunShaper
import android.text.TextPaint
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.CueGroup
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.alummahnow.fixtures.captionFile
import net.alummahnow.player.captions.CaptionVowelMarks
import net.alummahnow.player.captions.JOINING_SPACE
import net.alummahnow.player.captions.VowelMarkFont
import net.alummahnow.player.captions.VowelMarkSubtitleParserFactory
import net.alummahnow.player.captions.forStockView
import net.alummahnow.player.captions.vowelMarkRuns
import net.alummahnow.player.ui.CaptionStyle
import net.alummahnow.player.ui.CaptionStyleStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Quran text never reaches the font that adds vowel marks. The lines are the website's. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CaptionVowelMarksTest {
    private class Track(val name: String, val marked: List<String>, val cues: List<CaptionVowelMarks.Cue>)

    private val tracks: List<Track> = checkNotNull(javaClass.getResource("/caption-vowel-marks.vectors.json")).readText().let { json ->
        JSONObject(json).getJSONArray("tracks").let { all -> List(all.length(), all::getJSONObject) }.map { track ->
            val cues = track.getJSONArray("cues").let { list -> List(list.length(), list::getJSONObject) }
            Track(
                track.getString("name"),
                cues.map { it.getString("marked") },
                cues.map { CaptionVowelMarks.Cue(it.getString("marked").replace(Regex("[⟦⟧]"), ""), it.optBoolean("credited")) }
            )
        }
    }

    private fun drawn(text: String, runs: List<IntRange>) =
        runs.reversed().fold(text) { all, run -> all.replaceRange(run, "⟦${all.substring(run)}⟧") }

    @Test
    fun `marks only what is not Quran`() {
        assertTrue(tracks.size >= 20)
        for (track in tracks) {
            val found = track.cues.zip(CaptionVowelMarks.runs(track.cues)) { cue, runs -> drawn(cue.text, runs) }
            assertEquals(track.name, track.marked, found)
        }
    }

    /** The same through Media3's own reading of a caption file, with the credit line in the cue as it is served. */
    @Test
    fun `a caption file keeps the marks where they may be`() {
        // Texts a caption file holds as they are
        val plain = { text: String -> text.isNotEmpty() && text == text.trim() && text.none { it in "<&" } }
        for (track in tracks.filter { track -> track.cues.all { plain(it.text) } }) {
            val texts = track.cues.map { if (it.credited) "${it.text}\n\u200fالمصدر: مؤسسة القرآن" else it.text }
            val cues = captionFile("ar", *texts.toTypedArray())
            assertEquals(
                track.name,
                track.marked,
                cues.zip(track.cues) { cue, source -> drawn(source.text, vowelMarkRuns(checkNotNull(cue.text))) }
            )
        }
    }

    /** From the playback service to the screen, and nothing for other languages or a cue nobody read this way. */
    @Test
    fun `the marked parts cross to the screen`() {
        val cues = captionFile("ar-EG", "قال تعالى: ﴿قل هو الله أحد﴾ فأبشروا")
        val received = CueGroup.fromBundle(CueGroup(cues, 0).toBundle()).cues.single()
        assertEquals("⟦قال تعالى:⟧ ﴿قل هو الله أحد﴾ ⟦فأبشروا⟧", drawn(received.text.toString(), vowelMarkRuns(received.text!!)))
        assertTrue(vowelMarkRuns(captionFile("fa", "سلام").single().text!!).isEmpty())
        assertTrue(vowelMarkRuns("سلام").isEmpty())
    }

    /** After a jump Media3 asks for the cues from there first: a verse that began before it is still a verse. */
    @Test
    fun `a jump into a verse`() {
        val vtt = "WEBVTT\n\n00:00.000 --> 00:01.000\nقال تعالى: ﴿قل هو\n\n00:01.000 --> 00:02.000\nالله أحد﴾ فأبشروا\n".toByteArray()
        val format = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage("ar").build()
        val groups = mutableListOf<CuesWithTiming>()
        VowelMarkSubtitleParserFactory().create(format)
            .parse(vtt, 0, vtt.size, SubtitleParser.OutputOptions.cuesAfterThenRemainingCuesBefore(C.MICROS_PER_SECOND), groups::add)
        val text = groups.first { it.startTimeUs >= C.MICROS_PER_SECOND }.cues.single().text!!
        assertEquals("الله أحد﴾ ⟦فأبشروا⟧", drawn(text.toString(), vowelMarkRuns(text)))
    }

    private fun shaped(text: String, font: Typeface): PositionedGlyphs {
        val paint = TextPaint().apply {
            typeface = font
            textSize = 32f
        }
        return TextRunShaper.shapeTextRun(text, 0, text.length, 0, text.length, 0f, 0f, true, paint)
    }

    /** Android's own shaping adds the marks: glyphs beyond the letters, all of the font's own. */
    @Test
    fun `the font adds marks on Android`() {
        val font = checkNotNull(runBlocking { VowelMarkFont.load(RuntimeEnvironment.getApplication()) })
        val text = "السلام عليكم ورحمة الله وبركاته"
        val usual = shaped(text, Typeface.DEFAULT)
        val marked = shaped(text, font)
        assertTrue("${marked.glyphCount()} glyphs, ${usual.glyphCount()} usual", marked.glyphCount() >= usual.glyphCount() + 10)
        val files = (0 until marked.glyphCount()).map { marked.getFont(it).file?.name }.distinct()
        assertEquals(1, files.size)
        assertTrue("$files", files.single()!!.startsWith("tashkeel-captions"))
    }

    /** Android cuts a run at each space, and the marks of «إن» depend on the word after it. */
    @Test
    fun `a word's marks follow the words around it`() {
        val font = checkNotNull(runBlocking { VowelMarkFont.load(RuntimeEnvironment.getApplication()) })
        fun glyphs(text: String) = shaped(text, font).let { line -> List(line.glyphCount(), line::getGlyphId) }
        // The mark «إن» has on its last letter when no word follows
        val shadda = (glyphs("إن") - glyphs("إلا").toSet()).single { it !in glyphs("إن${JOINING_SPACE}شاء") }
        assertTrue("what the ordinary space does", shadda in glyphs("إن شاء"))
        val drawn = captionFile("ar", "إن شاء الله: ﴿قل هو﴾").single().forStockView(font).text.toString()
        assertEquals("\u2068إن${JOINING_SPACE}شاء${JOINING_SPACE}الله: ﴿قل هو﴾\u2069", drawn)
    }

    @Test
    fun `long lines are quick`() {
        val font = checkNotNull(runBlocking { VowelMarkFont.load(RuntimeEnvironment.getApplication()) })
        val words = "نبدأ معا من أول سورة الكهف إن شاء الله تعالى ثم ننتقل بعد ذلك إلى الحديث عن آداب طلب العلم وأهله".split(' ')
        val times = (0 until 200).map { i ->
            val line = List(16) { words[(i * 7 + it * (1 + i % 5)) % words.size] + if (it % 4 == 0) "" else "ي" }
                .joinToString(JOINING_SPACE.toString())
            val start = System.nanoTime()
            shaped(line, font)
            (System.nanoTime() - start) / 1e6
        }.sorted()
        println("vowel marks: median %.2f ms, slowest %.2f ms".format(times[100], times.last()))
        assertTrue("median ${times[100]} ms", times[100] < 16)
    }

    /** Media3's caption view reads every line from left to right unless it is isolated. */
    @Test
    fun `a line on the TV keeps its direction`() {
        val cue = captionFile("ar", "قال تعالى:\n﴿قل هو الله أحد﴾").single().forStockView(font = null)
        assertEquals("\u2068قال تعالى:\u2069\n\u2068﴿قل هو الله أحد﴾\u2069", cue.text.toString())
        assertEquals(listOf("قال تعالى:"), vowelMarkRuns(cue.text!!).map { cue.text!!.substring(it) })
    }

    @Test
    fun `off until chosen, then kept`() {
        val context: Context = RuntimeEnvironment.getApplication()
        assertFalse(CaptionStyleStore(context).load().vowelMarks)
        CaptionStyleStore(context).save(CaptionStyle(vowelMarks = true))
        assertTrue(CaptionStyleStore(context).load().vowelMarks)
        assertNotNull(context.assets.open("fonts/OFL-TashkeelCaptions.txt").use { it.readBytes() })
    }
}
