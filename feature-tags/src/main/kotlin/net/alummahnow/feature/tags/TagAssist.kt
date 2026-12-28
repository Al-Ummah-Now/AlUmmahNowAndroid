package net.alummahnow.feature.tags

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagCounterpart
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagRepository
import net.alummahnow.core.bridge.studio.TagRules
import net.alummahnow.core.bridge.studio.TagSource
import net.alummahnow.core.bridge.studio.TagSuggestion

/** Whose suggestions the tag boxes below this point ask for. */
class TagHelp(val repository: TagRepository, val channelId: String)

/** Null: the tag box works the same, without suggestions. */
val LocalTagHelp = staticCompositionLocalOf<TagHelp?> { null }

/** Tag boxes in [content] suggest what [repository] knows of [channelId]. */
@Composable
fun WithTagHelp(repository: TagRepository, channelId: String, content: @Composable () -> Unit) {
    val help = remember(repository, channelId) { TagHelp(repository, channelId) }
    CompositionLocalProvider(LocalTagHelp provides help, content = content)
}

/** What the suggestions under the box show now. */
internal data class TagGroups(
    /** Tags just added, in the other language. */
    val offers: List<TagCounterpart> = emptyList(),
    val fromItem: List<TagSuggestion> = emptyList(),
    val own: List<TagSuggestion> = emptyList()
)

/**
 * Asks for suggestions while the box is on the screen, and stops with it. No failure ever reaches the box: there is then
 * nothing to show. [added] and [dismissed] outlive a rotation; the answers are asked for again.
 */
@Stable
internal class TagAssist(
    private val help: TagHelp?,
    private val added: SnapshotStateList<String>,
    private val dismissed: SnapshotStateList<String>,
    tags: List<String>
) {
    private enum class Route { OWN, ITEM, COUNTERPARTS }

    /** Routes this server does not have are not asked again. */
    private val missing = mutableSetOf<Route>()
    private var known = tags.map(TagRules::key).toSet()
    private var own by mutableStateOf("" to emptyList<TagSuggestion>())
    private var fromItem by mutableStateOf(emptyList<TagSuggestion>())
    private val counterparts = mutableStateMapOf<String, TagCounterpart>()

    /** The server is still looking in the item. */
    var isLooking by mutableStateOf(false)
        private set

    private suspend fun <T : Any> ask(route: Route, call: suspend (TagHelp) -> T): T? {
        val asked = help?.takeIf { route !in missing } ?: return null
        val answer = runCatching { call(asked) }
        answer.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
            if (error is CoreError.NotFound) missing += route
            AunLog.w("tags", "no suggestions", "route" to route.name, "type" to error.javaClass.simpleName)
        }
        return answer.getOrNull()
    }

    suspend fun readOwn(query: String) {
        ask(Route.OWN) { it.repository.tagSuggestions(it.channelId, query) }?.let { own = query to it }
    }

    /** Asks again while more may come, for at most a minute. What comes later goes last: nothing moves under a finger. */
    suspend fun readItem(about: TagContext?, tags: List<String>) {
        if (about == null || about.isEmpty) {
            fromItem = emptyList()
            return
        }
        try {
            withTimeoutOrNull(ITEM_AT_MOST_MS) {
                var shown = emptyList<TagSuggestion>()
                do {
                    val answer = ask(Route.ITEM) { it.repository.itemTagSuggestions(it.channelId, about, tags) }
                    if (answer != null) {
                        shown = (shown + answer.suggestions).distinctBy { TagRules.key(it.tag) }
                        fromItem = shown
                    }
                    isLooking = answer?.isPending == true
                    if (isLooking) delay(ITEM_EVERY_MS)
                } while (isLooking)
            }
        } finally {
            isLooking = false
        }
    }

    /** Asks for the other language of every tag added since the form opened. */
    suspend fun readCounterparts(tags: List<String>) {
        added += tags.filter { TagRules.key(it) !in known }
        known = tags.map(TagRules::key).toSet()
        val answers = counterparts.values.mapNotNull { it.counterpart?.let(TagRules::key) }
        val asked = added.filter { TagRules.key(it) in known - counterparts.keys - answers.toSet() }.distinctBy(TagRules::key)
        if (asked.isEmpty()) return
        // Several added one after the other are asked for together
        delay(COUNTERPART_PAUSE_MS)
        asked.chunked(TagRules.MAX_COUNT).forEach { some ->
            ask(Route.COUNTERPARTS) { it.repository.tagCounterparts(it.channelId, some) }
                ?.forEach { counterparts[TagRules.key(it.tag)] = it }
        }
    }

    fun dismiss(tag: String) {
        dismissed += TagRules.key(tag)
    }

    /** Nothing that is on the item, was dismissed, or is in an earlier group; [channelOnly] leaves the glossary out. */
    fun groups(input: TagInput, channelOnly: Boolean): TagGroups {
        if (input.isFull) return TagGroups()
        val shown = (input.tags.map(TagRules::key) + dismissed).toMutableSet()
        val typed = TagRules.key(input.query)
        fun matches(suggestion: TagSuggestion) = typed in TagRules.key(suggestion.tag)
        val item = fromItem.filter { matches(it) && TagRules.key(it.tag) !in shown }.take(ITEM_SHOWN)
        shown += item.map { TagRules.key(it.tag) }
        val offers = added.mapNotNull { tag -> counterparts[TagRules.key(tag)].takeIf { tag in input } }
            .filter { offer -> offer.counterpart?.let { shown.add(TagRules.key(it)) } == true }
        val (query, answer) = own
        // The server also finds words that mean the same; until it has answered, the last answer is narrowed here
        val fresh = if (query == input.query) answer else answer.filter(::matches)
        // Before anything is typed: the channel's most used tags, nothing else
        val isChannelsOnly = channelOnly || input.query.isEmpty()
        val rest = fresh.filter { (!isChannelsOnly || it.source == TagSource.CHANNEL) && shown.add(TagRules.key(it.tag)) }
        return TagGroups(offers, item, rest.take(OWN_SHOWN))
    }

    private companion object {
        const val ITEM_EVERY_MS = 3_000L
        const val ITEM_AT_MOST_MS = 60_000L
        const val COUNTERPART_PAUSE_MS = 200L
        const val OWN_SHOWN = 8

        /** The next ones follow as these are added or dismissed. */
        const val ITEM_SHOWN = 10
    }
}

private val wordsSaver = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { mutableStateListOf<String>().apply { addAll(it) } }
)

/** Keeps the suggestions for [input] and [about] current, after a pause in typing and not at every letter. */
@Composable
internal fun rememberTagAssist(input: TagInput, about: TagContext?): TagAssist {
    val help = LocalTagHelp.current
    val added = rememberSaveable(saver = wordsSaver) { mutableStateListOf() }
    val dismissed = rememberSaveable(saver = wordsSaver) { mutableStateListOf() }
    val assist = remember(help) { TagAssist(help, added, dismissed, input.tags) }
    val tags by rememberUpdatedState(input.tags)
    LaunchedEffect(assist, input.query) {
        if (input.query.isNotEmpty()) delay(QUERY_PAUSE_MS)
        assist.readOwn(input.query)
    }
    var isChanged by remember(assist) { mutableStateOf(false) }
    LaunchedEffect(assist, about) {
        if (isChanged) delay(TEXT_PAUSE_MS)
        isChanged = true
        assist.readItem(about, tags)
    }
    LaunchedEffect(assist, input.tags) { assist.readCounterparts(input.tags) }
    return assist
}

private const val QUERY_PAUSE_MS = 250L
private const val TEXT_PAUSE_MS = 800L
