package net.alummahnow.feature.viewer.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.text.BreakIterator
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryExplore
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.explore.ExploreChannels
import net.alummahnow.feature.viewer.explore.ExploreTopics
import net.alummahnow.feature.viewer.explore.exploreSection

/**
 * A search that finished and found nothing: says so, then offers channels and topics from what Explore already loads,
 * with Explore's own headings and tiles. The suggestions load only while this shows; until they arrive, or when they
 * fail or are empty, their sections are left out.
 */
@Composable
internal fun EmptySearch(
    repository: CatalogRepository,
    query: String,
    filtered: Boolean,
    isBlocked: (String?, String?) -> Boolean,
    onResetFilters: () -> Unit,
    onChannel: (String) -> Unit,
    onTopic: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val language = currentLocale().language
    val explore by produceState<DiscoveryExplore?>(null, repository) {
        value = try {
            repository.discoveryExplore(null)
        } catch (_: IOException) {
            null
        } catch (_: CoreError) {
            null
        }
    }
    val channels = explore?.newChannels.orEmpty().filterNot { isBlocked(it.id, it.name) }.take(MAX_CHANNELS)
    val topics = explore?.categories.orEmpty().filter { it.count > 0 }.take(MAX_TOPICS)
    val title = stringResource(R.string.discovery_empty)
    LazyColumn(
        // A pane title is read out when the pane appears, so a screen reader hears the outcome without searching for it.
        modifier.fillMaxWidth().semantics { paneTitle = title }.testTag("search-empty"),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "message") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                if (query.isNotBlank()) {
                    Text(
                        aunString(R.string.search_empty_hint, isolate(shownQuery(query))),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (filtered) {
                    Button(onResetFilters, Modifier.padding(top = 4.dp)) { Text(stringResource(R.string.discovery_reset_filters)) }
                }
            }
        }
        if (channels.isNotEmpty()) {
            exploreSection(R.string.explore_new_channels) { ExploreChannels(channels, language, onChannel) }
        }
        if (topics.isNotEmpty()) {
            exploreSection(R.string.explore_categories) { ExploreTopics(topics, language, onTopic) }
        }
    }
}

/** The query on one line, cut with an ellipsis when long, never inside a letter and its marks. */
internal fun shownQuery(query: String): String {
    val line = query.trim().replace(WHITESPACE, " ")
    val letters = BreakIterator.getCharacterInstance().apply { setText(line) }
    val end = letters.next(MAX_SHOWN_LETTERS)
    return if (end == BreakIterator.DONE || end == line.length) line else line.substring(0, end).trimEnd() + "…"
}

private val WHITESPACE = Regex("\\s+")
private const val MAX_SHOWN_LETTERS = 40
private const val MAX_CHANNELS = 6
private const val MAX_TOPICS = 8
