package net.alummahnow.feature.viewer.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.FormatStyle
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryCategory
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.design.components.Thumbnail
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.components.rememberKeptAnswer
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.discovery.forCard
import net.alummahnow.feature.viewer.discovery.isBlockedBy

@Composable
fun ExploreScreen(
    catalog: CatalogRepository,
    live: LiveRepository?,
    onCategory: (String) -> Unit,
    onVideo: (String) -> Unit,
    onChannel: (String) -> Unit,
    onLive: (String) -> Unit,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false }
) {
    val locale = currentLocale()
    var language by rememberSaveable { mutableStateOf<String?>(null) }
    var trendingAttempt by rememberSaveable { mutableIntStateOf(0) }
    var exploreAttempt by rememberSaveable { mutableIntStateOf(0) }
    val trending by exploreLoad("trending", catalog, language, trendingAttempt) { catalog.exploreTrending(language) }
    val explore by exploreLoad("explore", catalog, language, exploreAttempt) { catalog.discoveryExplore(language) }
    val streams by exploreLoad("explore-live", live, null, 0) { live?.streams(LiveStatus.LIVE).orEmpty() }
    val liveNow = streams?.getOrNull().orEmpty()
        .filterNot { anyBlocked(it.channelId, it.channelName, it.collaborators, isBlocked) }

    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(LANGUAGES) { (code, label) ->
                    FilterChip(language == code, { language = code }, label = { Text(stringResource(label)) })
                }
            }
        }
        item {
            when {
                trending == null -> CircularProgressIndicator(Modifier.padding(16.dp))
                trending?.isFailure == true -> ExploreRetry { trendingAttempt++ }
                else -> {
                    val rail = trending?.getOrNull()
                    val videos = rail?.videos.orEmpty().filterNot { it.isBlockedBy(isBlocked) }
                    if (videos.isNotEmpty()) {
                        ExploreVideos(stringResource(trendingLabel(rail?.label)), videos, locale.language, onVideo)
                    }
                }
            }
        }
        val data = explore?.getOrNull()
        if (explore == null) item { CircularProgressIndicator(Modifier.padding(16.dp)) }
        if (explore?.isFailure == true) item { ExploreRetry { exploreAttempt++ } }
        val categories = data?.categories.orEmpty().filter { it.count > 0 }
        if (categories.isNotEmpty()) {
            exploreSection(R.string.explore_categories) { ExploreTopics(categories, locale.language, onCategory) }
        }
        if (liveNow.isNotEmpty()) {
            exploreSection(R.string.explore_live_now) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(liveNow, key = { it.id }) { stream ->
                        ExploreTile(stream.title, subtitle = stream.channelName, image = stream.thumbnailUrl) { onLive(stream.id) }
                    }
                }
            }
        }
        val channels = data?.newChannels.orEmpty().filterNot { isBlocked(it.id, it.name) }
        if (channels.isNotEmpty()) {
            exploreSection(R.string.explore_new_channels) { ExploreChannels(channels, locale.language, onChannel) }
        }
        data?.seasonal.orEmpty().forEach { rail ->
            val videos = rail.videos.filterNot { it.isBlockedBy(isBlocked) }
            if (videos.isNotEmpty()) {
                item(key = rail.id) {
                    val ends = runCatching { Instant.parse(rail.endsAt).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
                    val subtitle = joinMeta(
                        rail.subtitle.localized(locale.language).ifEmpty { null },
                        ends?.let { aunString(R.string.explore_ends, dateLabel(it, FormatStyle.MEDIUM)) }
                    )
                    Column {
                        if (subtitle.isNotEmpty()) {
                            Text(subtitle, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onBackground)
                        }
                        ExploreVideos(rail.title.localized(locale.language), videos, locale.language, onVideo)
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> exploreLoad(name: String, source: Any?, language: String?, attempt: Int, read: suspend () -> T) =
    rememberKeptAnswer(name, source, language, attempt) {
        try {
            Result.success(read())
        } catch (error: CoreError) {
            Result.failure(error)
        }
    }

/** A titled part of Explore; the empty search shows the same ones ([net.alummahnow.feature.viewer.search.EmptySearch]). */
internal fun LazyListScope.exploreSection(title: Int, content: @Composable () -> Unit) {
    item(key = title) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(title),
                Modifier.padding(horizontal = 16.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            content()
        }
    }
}

/** The topics as tiles, two to five in a row by width. */
@Composable
internal fun ExploreTopics(topics: List<DiscoveryCategory>, language: String, onTopic: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val columns = (maxWidth / 154.dp).toInt().coerceIn(2, 5)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            topics.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { topic -> CategoryTile(topic, language, Modifier.weight(1f)) { onTopic(topic.value) } }
                    repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The channels in a row. A remote enters it on the first one, also in Arabic, then on the one it left. */
@Composable
internal fun ExploreChannels(channels: List<DiscoveryEntity>, language: String, onChannel: (String) -> Unit) {
    val first = remember { FocusRequester() }
    LazyRow(
        modifier = Modifier.focusRestorer(first),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        itemsIndexed(channels, key = { _, channel -> channel.id }) { index, channel ->
            val modifier = if (index == 0) Modifier.focusRequester(first) else Modifier
            ExploreTile(channel.label(language), modifier, image = channel.avatarUrl) { onChannel(channel.id) }
        }
    }
}

@Composable
private fun ExploreVideos(title: String, videos: List<DiscoveryEntity>, language: String, onVideo: (String) -> Unit) {
    VideoRail(
        title = title,
        items = videos.map {
            VideoCardData(
                id = it.id,
                title = it.label(language),
                thumbnailUrl = it.thumbnailUrl,
                durationSeconds = it.duration?.toLong(),
                channelName = it.channelNameLocalized[language] ?: it.channelName,
                views = it.views,
                publishedAt = it.shownDate,
                credit = it.credit(language).forCard()
            )
        },
        onItemClick = { onVideo(it.id) },
        cardWidth = 280.dp
    )
}

@Composable
private fun CategoryTile(category: DiscoveryCategory, language: String, modifier: Modifier, onClick: () -> Unit) {
    val icon = when (category.value) {
        "islamic_history" -> Icons.Filled.AccountBalance
        "khutbah" -> Icons.Filled.Mic
        "islamic_nasheed" -> Icons.Filled.MusicNote
        "hajj_umrah" -> Icons.Filled.LocationOn
        "ramadan" -> Icons.Filled.NightsStay
        "islamic_lifestyle" -> Icons.Filled.Favorite
        else -> Icons.AutoMirrored.Filled.MenuBook
    }
    OutlinedCard(onClick = onClick, modifier = modifier) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(36.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp)) }
            Column {
                Text(
                    category.label.localized(language),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(countLabel(R.plurals.explore_video_count, category.count), maxLines = 1, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ExploreTile(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    image: String? = null,
    onClick: () -> Unit
) {
    OutlinedCard(onClick = onClick, modifier = modifier.width(if (image == null) 172.dp else 216.dp)) {
        image?.let { Thumbnail(it, durationSeconds = null) }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            subtitle?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun ExploreRetry(retry: () -> Unit) {
    Button(retry, Modifier.padding(horizontal = 16.dp)) { Text(stringResource(R.string.explore_retry)) }
}

private fun Map<String, String>.localized(language: String): String = this[language] ?: this["en"].orEmpty()

private fun trendingLabel(label: String?): Int = when (label) {
    "new_this_week" -> R.string.explore_new_week
    "trending_this_week" -> R.string.explore_trending_week
    "popular_this_month" -> R.string.explore_popular_month
    else -> R.string.explore_trending
}

private val LANGUAGES = listOf(
    null to R.string.discovery_all,
    "en" to R.string.discovery_english,
    "ar" to R.string.discovery_arabic
)
