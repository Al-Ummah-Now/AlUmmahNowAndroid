package net.alummahnow.fixtures

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.SubtitleParser
import net.alummahnow.player.captions.VowelMarkSubtitleParserFactory

/** The cues of a caption file in [language] with these [texts], one after another, as the apps' players read it. */
@OptIn(UnstableApi::class)
internal fun captionFile(language: String, vararg texts: String): List<Cue> {
    val vtt = "WEBVTT\n\n" + texts.withIndex().joinToString("\n\n") { (i, text) ->
        "00:00:%02d.000 --> 00:00:%02d.000\n%s".format(java.util.Locale.ROOT, i, i + 1, text.trim('\n'))
    }
    val format = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage(language).build()
    val data = vtt.toByteArray()
    return buildList {
        VowelMarkSubtitleParserFactory().create(format).parse(data, 0, data.size, SubtitleParser.OutputOptions.allCues()) {
            addAll(it.cues)
        }
    }
}
