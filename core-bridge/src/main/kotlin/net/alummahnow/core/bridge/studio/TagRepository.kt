package net.alummahnow.core.bridge.studio

/** Where a suggested tag was found. */
enum class TagSource(val apiValue: String) {
    CHANNEL("channel"),
    GLOSSARY("glossary"),
    TITLE("title"),
    DESCRIPTION("description"),
    TRANSCRIPT("transcript"),
    TRANSLATION("translation");

    companion object {
        /** Null for one a newer server knows and this app doesn't: the tag is still offered. */
        fun from(value: String?): TagSource? = entries.firstOrNull { it.apiValue == value }
    }
}

data class TagSuggestion(val tag: String, val source: TagSource?)

/** Tags found in one item. [isPending]: more may come, the same question is asked again. */
data class ItemTagSuggestions(val suggestions: List<TagSuggestion>, val isPending: Boolean)

/** [tag] in the other language; null when there is none. */
data class TagCounterpart(val tag: String, val counterpart: String?, val language: String?)

/** What tags are looked for in: a video that is there already, or only the words of a form. Texts are by language. */
data class TagContext(
    val videoId: String? = null,
    val title: Map<String, String> = emptyMap(),
    val description: Map<String, String> = emptyMap()
) {
    val isEmpty: Boolean get() = videoId == null && title.isEmpty() && description.isEmpty()

    companion object {
        private const val MAX_TITLE = 1000
        private const val MAX_DESCRIPTION = 5000

        /** The form's texts, each under the language it is written in. Several titles are one batch's. */
        fun of(titles: List<String>, description: String): TagContext =
            TagContext(title = byLanguage(titles, MAX_TITLE), description = byLanguage(listOf(description), MAX_DESCRIPTION))

        /** [video] with the title and description as they are being edited: what the form no longer says is not looked in. */
        fun of(video: StudioVideo, title: String, description: String): TagContext {
            val typed = of(listOf(title), description)
            return TagContext(
                videoId = video.id,
                title = video.titleLocalized.besides(video.title, MAX_TITLE) + typed.title,
                description = video.descriptionLocalized.besides(video.description, MAX_DESCRIPTION) + typed.description
            )
        }

        /** The texts the form does not show: [edited] is the one it does. */
        private fun Map<String, String>.besides(edited: String, max: Int): Map<String, String> {
            val shown = edited.trim()
            val others = if (shown.isEmpty()) LANGUAGES else LANGUAGES - TagRules.languageOf(shown)
            return mapValues { it.value.trim() }
                .filter { (language, text) -> language in others && text.isNotEmpty() && text != shown }
                .mapValues { it.value.take(max) }
        }

        private fun byLanguage(texts: List<String>, max: Int): Map<String, String> = texts.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .groupBy(TagRules::languageOf)
            .mapValues { (_, same) -> same.joinToString("\n").take(max) }

        private val LANGUAGES = setOf("ar", "en")
    }
}

/** Help for the tag box. A server that predates it answers 404; the box works without. */
interface TagRepository {
    /** The channel's own tags, most used first, then the shared glossary's; for the word being typed when there is one. */
    suspend fun tagSuggestions(channelId: String, query: String): List<TagSuggestion>

    /** Tags found in the item itself. [tags] are on it already. */
    suspend fun itemTagSuggestions(channelId: String, about: TagContext, tags: List<String>): ItemTagSuggestions

    /** Each of [tags] (at most [TagRules.MAX_COUNT]) in the other language. */
    suspend fun tagCounterparts(channelId: String, tags: List<String>): List<TagCounterpart>
}
