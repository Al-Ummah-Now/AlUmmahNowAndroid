package net.alummahnow.player.captions

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.text.VoiceSpan
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.ui.SubtitleView
import net.alummahnow.core.bridge.media.splitQuranCredit

/**
 * Reads caption files as Media3 does and marks the parts of each Arabic cue that the vowel marks font may draw
 * ([CaptionVowelMarks]). A verse can run over several cues, so this needs the whole file: a screen only gets the cue on
 * now. A cue nobody marked is never drawn with the font.
 *
 * The mark is a [VoiceSpan] with a name of our own: Media3 keeps those when a cue goes from the playback service to the
 * screen, and draws nothing for them.
 */
@OptIn(UnstableApi::class)
class VowelMarkSubtitleParserFactory(
    private val base: SubtitleParser.Factory = DefaultSubtitleParserFactory()
) : SubtitleParser.Factory by base {
    override fun create(format: Format): SubtitleParser {
        val parser = base.create(format)
        return if (CaptionVowelMarks.isArabic(format.language)) VowelMarkSubtitleParser(parser) else parser
    }
}

@OptIn(UnstableApi::class)
private class VowelMarkSubtitleParser(private val base: SubtitleParser) : SubtitleParser by base {
    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>
    ) {
        val all = mutableListOf<CuesWithTiming>()
        base.parse(data, offset, length, SubtitleParser.OutputOptions.allCues()) { all += it }
        val runs = runsByText(all)
        fun emit(group: CuesWithTiming) {
            val cues = group.cues.map { cue -> mark(cue, runs[cue.text?.toString()].orEmpty()) }
            output.accept(CuesWithTiming(cues, group.startTimeUs, group.durationUs))
        }
        // After a jump the player asks for the cues from there first, in an order that says nothing about the file's
        if (outputOptions.startTimeUs == C.TIME_UNSET) all.forEach(::emit) else base.parse(data, offset, length, outputOptions, ::emit)
    }

    /** One text can stand in a verse once and outside it elsewhere: then it gets no marks anywhere. */
    private fun runsByText(groups: List<CuesWithTiming>): Map<String, List<IntRange>> {
        val texts = mutableListOf<String>()
        var before = emptyList<String>()
        for (group in groups) {
            val now = group.cues.mapNotNull { it.text?.toString() }
            // While cues overlap, one that goes on is in the next group again
            texts += now - before.toSet()
            before = now
        }
        val runs = CaptionVowelMarks.runs(texts.map { text -> splitQuranCredit(text).let { CaptionVowelMarks.Cue(it.text, it.credited) } })
        return texts.zip(runs).groupBy({ it.first }, { it.second }).mapValues { (_, found) -> found.distinct().singleOrNull().orEmpty() }
    }

    private fun mark(cue: Cue, runs: List<IntRange>): Cue {
        val text = cue.text ?: return cue
        if (runs.isEmpty()) return cue
        val marked = SpannableString(text)
        runs.forEach { marked.setSpan(VoiceSpan(VOWEL_MARKS), it.first, it.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return cue.buildUpon().setText(marked).build()
    }
}

private const val VOWEL_MARKS = "aun:vowel-marks"

/** The parts of a cue's text the vowel marks font may draw, as [VowelMarkSubtitleParserFactory] marked them. */
@OptIn(UnstableApi::class)
internal fun vowelMarkRuns(text: CharSequence): List<IntRange> {
    val spans = text as? Spanned ?: return emptyList()
    return spans.getSpans(0, spans.length, VoiceSpan::class.java)
        .filter { it.name == VOWEL_MARKS }
        .map { spans.getSpanStart(it) until spans.getSpanEnd(it) }
        // A cue sent to the screen can come with each span twice
        .distinct()
        .sortedBy { it.first }
}

/** The media sources of every player that shows captions: Media3's own, with captions read by [VowelMarkSubtitleParserFactory]. */
@OptIn(UnstableApi::class)
fun captionedMediaSources(context: Context): DefaultMediaSourceFactory =
    DefaultMediaSourceFactory(context).setSubtitleParserFactory(VowelMarkSubtitleParserFactory())

/**
 * The cues of Media3's own caption [view]: each line reads in its own direction, and the vowel marks font, while [chosen],
 * is on the parts it may draw.
 */
@OptIn(UnstableApi::class)
@Composable
fun StockViewCaptions(player: Player, view: SubtitleView, chosen: Boolean) {
    val font = rememberVowelMarkFont(chosen)
    DisposableEffect(player, view, font) {
        fun show(cues: List<Cue>) = view.setCues(cues.map { it.forStockView(font) })
        // The view's own listener was added first, so this one has the last word on each change
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) = show(cueGroup.cues)
        }
        player.addListener(listener)
        if (player.isCommandAvailable(Player.COMMAND_GET_TEXT)) show(player.currentCues.cues)
        onDispose { player.removeListener(listener) }
    }
}

/**
 * Media3's caption view lays every line out from left to right, which in Arabic moves the full stop to the wrong end and
 * takes a verse out of its brackets. Isolated, a line keeps the direction of its first letter.
 */
@OptIn(UnstableApi::class)
internal fun Cue.forStockView(font: Typeface?): Cue {
    val own = text ?: return this
    val styled = SpannableStringBuilder(own)
    if (font != null) {
        for (run in vowelMarkRuns(own)) {
            run.filter { own[it] == ' ' }.forEach { styled.replace(it, it + 1, JOINING_SPACE.toString()) }
            styled.setSpan(FontSpan(font), run.first, run.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
    var end = styled.length
    while (end >= 0) {
        val start = styled.lastIndexOf('\n', end - 1) + 1
        if (end > start) styled.insert(end, POP_ISOLATE).insert(start, FIRST_STRONG_ISOLATE)
        end = start - 1
    }
    return buildUpon().setText(styled).build()
}

private const val FIRST_STRONG_ISOLATE = "\u2068"
private const val POP_ISOLATE = "\u2069"
