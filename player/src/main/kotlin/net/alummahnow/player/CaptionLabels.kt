package net.alummahnow.player

import net.alummahnow.core.bridge.model.CaptionNote
import net.alummahnow.core.bridge.model.SubtitleTrack

/**
 * Caption track names in the app's language, as the website's `toPlayerTextTracks` builds them: the language's name
 * from the shared list of caption languages, then "(auto-translated)" or "(auto-generated)" for a machine track. A
 * language outside that list uses the server's own en/ar name, else the track's label.
 */
object CaptionLabels {
    private val NAMES: Map<String, Pair<String, String>> = mapOf(
        "ar" to ("Arabic" to "العربية"),
        "en" to ("English" to "الإنجليزية"),
        "ur" to ("Urdu" to "الأردية"),
        "fr" to ("French" to "الفرنسية"),
        "id" to ("Indonesian" to "الإندونيسية"),
        "tr" to ("Turkish" to "التركية"),
        "ms" to ("Malay" to "الملايو"),
        "bn" to ("Bengali" to "البنغالية"),
        "de" to ("German" to "الألمانية"),
        "es" to ("Spanish" to "الإسبانية")
    )

    private val NOTES: Map<CaptionNote, Pair<String, String>> = mapOf(
        CaptionNote.AUTO_TRANSLATED to ("auto-translated" to "ترجمة آلية"),
        CaptionNote.AUTO_GENERATED to ("auto-generated" to "تفريغ آلي")
    )

    fun label(track: SubtitleTrack, uiLanguage: String): String {
        val arabic = uiLanguage == "ar"
        val known = NAMES[track.language.lowercase()]
        if (known == null) {
            track.labelLocalized[if (arabic) "ar" else "en"]?.let { return it }
            return track.label.ifBlank { track.language }
        }
        val name = if (arabic) known.second else known.first
        val note = track.note?.let { NOTES.getValue(it) }?.let { if (arabic) it.second else it.first }
        return if (note == null) name else "$name ($note)"
    }
}
