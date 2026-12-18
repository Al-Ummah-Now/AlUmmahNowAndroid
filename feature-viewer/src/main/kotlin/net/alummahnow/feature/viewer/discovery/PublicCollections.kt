package net.alummahnow.feature.viewer.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.format.currentLocale
import net.alummahnow.feature.viewer.R

@Composable
fun PublicChannelScreen(
    repository: CatalogRepository,
    id: String,
    byHandle: Boolean,
    onOpen: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false }
) {
    var attempt by remember(id, byHandle) { mutableIntStateOf(0) }
    val state by produceState<Result<PublicChannel>?>(null, repository, id, byHandle, attempt) {
        value = null
        value = readPublic { repository.publicChannel(id, byHandle) }
    }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val channel = state?.getOrNull()
        when {
            state == null -> CircularProgressIndicator(Modifier.padding(16.dp))
            channel == null -> CollectionRetry { attempt++ }
            isBlocked(channel.channel.id, channel.channel.name) -> Text(
                stringResource(R.string.collection_channel_hidden),
                Modifier.padding(16.dp)
            )
            else -> ChannelBody(channel, repository, onOpen, isBlocked)
        }
    }
}

@Composable
private fun ChannelBody(
    channel: PublicChannel,
    repository: CatalogRepository,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean
) {
    val language = currentLocale().language
    val header = channel.channel
    var selection by rememberSaveable(header.id) { mutableStateOf(channel.defaultTab) }
    val active = selection.takeIf { id -> channel.tabs.any { it.id == id } } ?: channel.tabs.firstOrNull()?.id ?: "home"
    SectionHeader(header.label(language))
    ChannelTabs(channel.tabs, active, language, choose = { selection = it })
    val populated = channel.sections.filter { section -> section.populatedContent?.hasItems() == true }
    when {
        active == "home" && populated.isNotEmpty() -> LazyColumn {
            populated.forEach { section ->
                sectionItems(section, onOpen, isBlocked)
            }
        }
        active == "channels" -> LazyColumn {
            val items = populated.flatMap { it.populatedContent?.channels.orEmpty() }.distinctBy { it.id }
            entityRows(items.filterNot { isBlocked(it.id, it.name) }, "channel", onOpen)
        }
        active == "about" -> LazyColumn {
            item {
                val bio = header.descriptionLocalized[language] ?: header.description
                if (!bio.isNullOrBlank()) Text(bio, Modifier.padding(16.dp))
                header.handle?.let { Text("@$it", Modifier.padding(horizontal = 16.dp)) }
            }
        }
        else -> ChannelTabContent(repository, header.id, active, onOpen, isBlocked)
    }
}

@Composable
private fun ChannelTabs(tabs: List<PublicChannelTab>, active: String, language: String, choose: (String) -> Unit) {
    if (tabs.isEmpty()) return
    BoxWithConstraints {
        val priority = when {
            maxWidth >= 840.dp -> tabs.size
            maxWidth >= 600.dp -> 4
            else -> 2
        }
        val overflow = tabs.drop(priority)
        var menuOpen by remember { mutableStateOf(false) }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tabs.take(priority), key = { it.id }) { tab ->
                FilterChip(active == tab.id, { choose(tab.id) }, label = { Text(tab.label(language), maxLines = 1) })
            }
            if (overflow.isNotEmpty()) {
                item("more") {
                    Box {
                        val selected = overflow.firstOrNull { it.id == active }
                        FilterChip(selected != null, { menuOpen = true }, label = {
                            Text(selected?.label(language) ?: stringResource(R.string.discovery_more_types), maxLines = 1)
                        })
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            overflow.forEach { tab ->
                                DropdownMenuItem(
                                    text = { Text(tab.label(language)) },
                                    onClick = {
                                        menuOpen = false
                                        choose(tab.id)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelTabContent(
    repository: CatalogRepository,
    id: String,
    tab: String,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean
) {
    var entries by remember(id, tab) { mutableStateOf(emptyList<DiscoveryEntity>()) }
    var next by remember(id, tab) { mutableStateOf<String?>(null) }
    var cursor by remember(id, tab) { mutableStateOf<String?>(null) }
    var attempt by remember(id, tab) { mutableIntStateOf(0) }
    var loading by remember(id, tab) { mutableStateOf(true) }
    var failed by remember(id, tab) { mutableStateOf(false) }
    LaunchedEffect(repository, id, tab, cursor, attempt) {
        loading = true
        val result = readPublic { repository.publicChannelContent(id, tab, cursor) }
        failed = result.isFailure
        result.getOrNull()?.let { page ->
            next = page.cursor?.takeUnless { it == cursor }
            entries = (entries + page.items).distinctBy { it.id }
        }
        loading = false
    }
    val type = when (tab) {
        "live" -> "live"
        "playlists" -> "playlist"
        "community" -> "post"
        else -> "video"
    }
    val visible = entries.filterNot { isBlocked(it.channelId, it.channelName) }
    LazyColumn {
        entityRows(visible, type, onOpen)
        item {
            when {
                loading -> CircularProgressIndicator(Modifier.padding(16.dp))
                failed -> CollectionRetry { attempt++ }
                next != null -> Button({ cursor = next }, Modifier.padding(16.dp)) { Text(stringResource(R.string.discovery_more)) }
                visible.isEmpty() -> Text(stringResource(R.string.discovery_empty), Modifier.padding(16.dp))
            }
        }
    }
}

private fun LazyListScope.sectionItems(
    section: PublicChannelSection,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean
) {
    val content = section.populatedContent ?: return
    val spotlight = content.spotlight?.let { listOfNotNull(it.trailer ?: it.returning) }.orEmpty()
    val videos = (spotlight + content.videos).distinctBy { it.id }.filterNot { isBlocked(it.channelId, it.channelName) }
    val channels = content.channels.filterNot { isBlocked(it.id, it.name) }
    val other = listOf(
        "playlist" to (listOfNotNull(content.playlist) + content.playlists),
        "channel" to channels,
        "live" to content.streams,
        "post" to content.posts
    ).map { (type, items) -> type to items.filterNot { isBlocked(it.channelId, it.channelName) } }
    if (videos.isEmpty() && other.all { it.second.isEmpty() }) return
    item(key = section.id) {
        val language = currentLocale().language
        val title = section.title?.trim()?.takeUnless { it.isEmpty() || GENERIC_SECTION.matches(it) }
            ?: stringResource(sectionTitle(section))
        Column {
            if (videos.isEmpty()) {
                SectionHeader(title)
            } else {
                VideoRail(
                    title,
                    videos.map { it.card(language) },
                    onItemClick = { onOpen("video", it.id) },
                    cardWidth = 256.dp
                )
            }
            other.forEach { (type, items) ->
                if (items.isNotEmpty()) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        items(
                            items.distinctBy {
                                it.id
                            },
                            key = { it.id }
                        ) { item -> EntityRow(item, Modifier.size(224.dp, 100.dp)) { onOpen(type, item.id) } }
                    }
                }
            }
        }
    }
}

@Composable
fun PublicPlaylistScreen(
    repository: CatalogRepository,
    id: String,
    onVideo: (String) -> Unit,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false }
) {
    var attempt by remember(id) { mutableIntStateOf(0) }
    val language = currentLocale().language
    val result by produceState<Result<net.alummahnow.core.bridge.catalog.PublicPlaylist>?>(null, repository, id, attempt) {
        value = null
        value = readPublic { repository.publicPlaylist(id) }
    }
    LazyColumn(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val data = result?.getOrNull()
        if (data == null) {
            item {
                if (result == null) CircularProgressIndicator(Modifier.padding(16.dp)) else CollectionRetry { attempt++ }
            }
        } else {
            item {
                SectionHeader(data.playlist.label(language))
                val description = data.playlist.descriptionLocalized[language] ?: data.playlist.description
                description?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
            }
            itemsIndexed(
                data.videos.filterNot { isBlocked(it.channelId, it.channelName) },
                key = { index, video -> "$index:${video.id}" }
            ) { _, video ->
                val entity = DiscoveryEntity(
                    video.id,
                    title = video.title.fallback,
                    titleLocalized = video.title.translations,
                    channelName = video.channelName,
                    thumbnailUrl = video.thumbnailUrl
                )
                EntityRow(entity) { onVideo(video.id) }
            }
        }
    }
}

private fun LazyListScope.entityRows(items: List<DiscoveryEntity>, type: String, onOpen: (String, String) -> Unit) {
    items(items, key = { it.id }) { entity -> EntityRow(entity) { onOpen(type, entity.id) } }
}

@Composable
private fun EntityRow(item: DiscoveryEntity, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val image = item.thumbnailUrl ?: item.avatarUrl
    Surface(onClick = onOpen, modifier = modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(item.label(currentLocale().language), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = item.channelName?.let { name -> { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            leadingContent = image?.let { url -> { AsyncImage(url, null, Modifier.size(76.dp, 50.dp)) } }
        )
    }
}

@Composable
private fun CollectionRetry(retry: () -> Unit) {
    Button(retry, Modifier.padding(16.dp)) { Text(stringResource(DesignR.string.aun_retry)) }
}

private suspend fun <T> readPublic(load: suspend () -> T): Result<T> = try {
    Result.success(load())
} catch (error: CoreError) {
    Result.failure(error)
}

private fun PublicChannelTab.label(language: String) = nameLocalized[language] ?: name

private fun net.alummahnow.core.bridge.catalog.PublicChannelSectionContent.hasItems() =
    videos.isNotEmpty() ||
        playlist != null ||
        playlists.isNotEmpty() ||
        channels.isNotEmpty() ||
        streams.isNotEmpty() ||
        posts.isNotEmpty() ||
        spotlight?.let { it.trailer != null || it.returning != null } == true

private fun DiscoveryEntity.card(language: String) = VideoCardData(
    id,
    label(language),
    thumbnailUrl,
    duration?.toLong(),
    channelNameLocalized[language] ?: channelName,
    views ?: 0
)

private fun sectionTitle(section: PublicChannelSection): Int = when (section.type) {
    "channel_spotlight", "featured_videos" -> R.string.collection_featured
    "recent_uploads" -> R.string.collection_uploads
    "popular_uploads" -> R.string.collection_popular
    "shorts" -> if (section.sort == "popular") R.string.collection_popular_shorts else R.string.collection_shorts
    "live_streams" -> if (section.liveFilter == "past") R.string.collection_past_live else R.string.collection_live
    "liked_videos" -> R.string.collection_liked
    "single_playlist", "multiple_playlists", "created_playlists" -> R.string.discovery_playlists
    "featured_channels", "subscribed_channels" -> R.string.discovery_channels
    "community_posts" -> R.string.discovery_posts
    else -> R.string.discovery_videos
}

private val GENERIC_SECTION = Regex("[a-z_]+ section")
