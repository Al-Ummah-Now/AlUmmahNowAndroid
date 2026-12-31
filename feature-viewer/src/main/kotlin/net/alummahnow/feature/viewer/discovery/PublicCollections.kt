package net.alummahnow.feature.viewer.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import java.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.core.bridge.catalog.PublicChannel
import net.alummahnow.core.bridge.catalog.PublicChannelSection
import net.alummahnow.core.bridge.catalog.PublicChannelSectionContent
import net.alummahnow.core.bridge.catalog.PublicChannelTab
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.anyBlocked
import net.alummahnow.core.bridge.model.isBlockedBy
import net.alummahnow.core.bridge.viewer.ViewerRejected
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.ShortCard
import net.alummahnow.design.components.ShortsColumns
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.components.rememberKept
import net.alummahnow.design.components.rememberKeptAnswer
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.joinMeta
import net.alummahnow.feature.live.ChannelLiveCard
import net.alummahnow.feature.live.ChannelLiveError
import net.alummahnow.feature.live.ChannelLiveState
import net.alummahnow.feature.live.LiveCard
import net.alummahnow.feature.live.channelLiveItems
import net.alummahnow.feature.live.creditChannels
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.noticeFor

@Composable
fun PublicChannelScreen(
    repository: CatalogRepository,
    id: String,
    byHandle: Boolean,
    onOpen: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    isBlocked: (String?, String?) -> Boolean = { _, _ -> false },
    viewer: ViewerRepository? = null,
    onSignIn: (() -> Unit)? = null,
    isOwnChannel: (channelId: String, ownerUserId: String?) -> Boolean = { _, _ -> false },
    /** What is live on the channel; without it the page has no live card and no Live tab. */
    live: LiveRepository? = null,
    /** Opens a Short among this channel's (channel id, Short id); without it [onOpen] gets it as a "short". */
    onShort: ((String, String) -> Unit)? = null
) {
    var attempt by remember(id, byHandle) { mutableIntStateOf(0) }
    var state by rememberKept("channel", repository, id, byHandle) { mutableStateOf<Result<PublicChannel>?>(null) }

    // A page that is there stays when it is read again and that fails
    suspend fun read() {
        val answer = readPublic { repository.publicChannel(id, byHandle) }
        if (answer.isSuccess || state?.isSuccess != true) state = answer
    }
    LaunchedEffect(repository, id, byHandle, attempt) { read() }
    val channel = state?.getOrNull()
    if (channel != null && viewer != null) {
        // The person sees the channel's videos: they are not "new" in the list of subscriptions any more
        LaunchedEffect(viewer, channel.channel.id) { viewer.visited(channel.channel.id) }
    }
    val open: (String, String) -> Unit = { type, item ->
        val of = channel?.channel?.id
        if (type == "short" && onShort != null && of != null) onShort(of, item) else onOpen(type, item)
    }
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when {
            state == null -> CircularProgressIndicator(Modifier.padding(16.dp))
            channel == null -> CollectionRetry {
                state = null
                attempt++
            }
            isBlocked(channel.channel.id, channel.channel.name) -> Text(
                stringResource(R.string.collection_channel_hidden),
                Modifier.padding(16.dp)
            )
            else -> ChannelBody(channel, repository, open, isBlocked, viewer, onSignIn, isOwnChannel, live) { read() }
        }
    }
}

private suspend fun ViewerRepository.visited(channelId: String) {
    try {
        visitChannel(channelId)
    } catch (e: CoreError) {
        noticeFor(e, "channel_visit")
    } catch (e: ViewerRejected) {
        noticeFor(e, "channel_visit")
    }
}

/** The channel's live streams, read while its page is on screen. Null without [live]. */
@Composable
private fun rememberChannelLive(channelId: String, live: LiveRepository?): ChannelLiveState? {
    val nowMs = LocalNowMs.current
    val state = remember(channelId, live) { live?.let { ChannelLiveState(channelId, it) { Instant.ofEpochMilli(nowMs()) } } } ?: return null
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Stops in the background, and reads again on the way back
    LaunchedEffect(state, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { state.follow() } }
    return state
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelBody(
    channel: PublicChannel,
    repository: CatalogRepository,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean,
    viewer: ViewerRepository?,
    onSignIn: (() -> Unit)?,
    isOwnChannel: (channelId: String, ownerUserId: String?) -> Boolean,
    liveRepository: LiveRepository?,
    reload: suspend () -> Unit
) {
    val language = currentLocale().language
    val header = channel.channel
    val scope = rememberCoroutineScope()
    val live = rememberChannelLive(header.id, liveRepository)
    val tabs = channel.tabs.filter { it.id != "live" || live?.isEmpty == false }
    var selection by rememberSaveable(header.id) { mutableStateOf(channel.defaultTab) }
    val active = selection.takeIf { id -> tabs.any { it.id == id } } ?: tabs.firstOrNull()?.id ?: "home"
    var refreshes by remember(header.id) { mutableIntStateOf(0) }
    var refreshing by remember(header.id) { mutableStateOf(false) }
    ChannelIdentity(header, viewer, onSignIn, showSubscribe = !isOwnChannel(header.id, header.userId))
    ChannelTabs(tabs, active, language, keep = "live".takeIf { live?.onAir?.isNotEmpty() == true }, choose = { selection = it })
    val populated = channel.sections.filter { section ->
        val content = section.populatedContent ?: return@filter false
        if (section.type == COLLABORATIONS_SECTION) !content.credited(isBlocked).isEmpty() else content.hasItems()
    }
    val showsSections = active == "home" && populated.isNotEmpty()
    // The streams on air that the creator's own sections show: the page shows each once
    val inSections = populated.flatMap {
        it.populatedContent?.streams.orEmpty()
    }.filter { it.status == LiveStatus.LIVE }.map { it.id }.toSet()
    if (live != null) {
        val onAir = live.onAir.map { it.id }.toSet()
        // What is on air changed: the sections that list live streams are read again
        LaunchedEffect(onAir, live.hasReadOnAir) {
            val listed = populated.any { it.type == "live_streams" && it.liveFilter != "past" }
            if (live.hasReadOnAir && listed && inSections != onAir) reload()
        }
    }
    val now = live?.onAir.orEmpty().filterNot { active == "live" || (showsSections && it.id in inSections) }
    val lead: (@Composable () -> Unit)? = if (now.isEmpty() && live?.hasFailed != true) {
        null
    } else {
        {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                now.forEach { stream -> ChannelLiveCard(stream, onClick = { onOpen("live", stream.id) }) }
                if (live?.hasFailed == true) ChannelLiveError(onRetry = { scope.launch { live.load() } })
            }
        }
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                coroutineScope {
                    launch { reload() }
                    launch { live?.load() }
                }
                refreshes++
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize()
    ) {
        when {
            showsSections -> LazyColumn(Modifier.fillMaxSize()) {
                lead(lead)
                populated.forEach { section ->
                    sectionItems(section, onOpen, isBlocked)
                }
            }
            active == "channels" -> LazyColumn(Modifier.fillMaxSize()) {
                lead(lead)
                val items = populated.flatMap { it.populatedContent?.channels.orEmpty() }.distinctBy { it.id }
                entityRows(items.filterNot { isBlocked(it.id, it.name) }, "channel", onOpen)
            }
            active == "about" -> LazyColumn(Modifier.fillMaxSize()) {
                lead(lead)
                item {
                    val bio = header.descriptionLocalized[language] ?: header.description
                    if (!bio.isNullOrBlank()) Text(bio, Modifier.padding(16.dp))
                    header.handle?.let { Text("@$it", Modifier.padding(horizontal = 16.dp)) }
                }
            }
            active == "live" && live != null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(240.dp),
                modifier = Modifier.fillMaxSize().testTag("channel-live-tab"),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (lead != null) item(key = "live-now", span = { GridItemSpan(maxLineSpan) }) { lead() }
                channelLiveItems(live, onOpen = { onOpen("live", it) }, onMore = { scope.launch { live.loadMorePast() } })
            }
            else -> ChannelTabContent(repository, header.id, active, refreshes, onOpen, isBlocked, lead)
        }
    }
}

/** What is live, above a tab's own content. */
private fun LazyListScope.lead(content: (@Composable () -> Unit)?) {
    if (content != null) item(key = "live-now") { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { content() } }
}

@Composable
private fun ChannelIdentity(header: DiscoveryEntity, viewer: ViewerRepository?, onSignIn: (() -> Unit)?, showSubscribe: Boolean) {
    val language = currentLocale().language
    val name = header.label(language)
    val contentColor = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        header.coverUrl?.let { cover ->
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                AsyncImage(
                    cover,
                    null,
                    Modifier.fillMaxWidth().height((maxWidth / 5).coerceAtMost(128.dp)).clip(MaterialTheme.shapes.medium),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DiscoveryAvatar(header.avatarUrl, name, Modifier.size(58.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val details = joinMeta(
                    header.handle?.let { "@$it" },
                    header.subscribersCount?.takeIf { it > 0 }?.let {
                        countLabel(R.plurals.collection_subscriber_count, it)
                    }
                )
                if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodySmall, color = contentColor)
            }
        }
        (header.descriptionLocalized[language] ?: header.description)?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = contentColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (showSubscribe) ChannelSubscribeButton(header.id, viewer, onSignIn)
    }
}

/** [keep] is a tab that is always in the row, whatever fits beside it. */
@Composable
private fun ChannelTabs(tabs: List<PublicChannelTab>, active: String, language: String, keep: String?, choose: (String) -> Unit) {
    if (tabs.isEmpty()) return
    BoxWithConstraints {
        val priority = when {
            maxWidth >= 840.dp -> tabs.size
            maxWidth >= 600.dp -> 4
            else -> 2
        }
        val kept = tabs.drop(priority).filter { it.id == keep }
        val shown = tabs.take(priority) + kept
        val overflow = tabs - shown.toSet()
        var menuOpen by remember { mutableStateOf(false) }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(shown, key = { it.id }) { tab ->
                FilterChip(active == tab.id, { choose(tab.id) }, label = { Text(tab.label(language), maxLines = 1) })
            }
            if (overflow.isNotEmpty()) {
                item("more") {
                    Box {
                        val selected = overflow.firstOrNull { it.id == active }
                        FilterChip(selected != null, { menuOpen = true }, modifier = Modifier.testTag("channel-more-tabs"), label = {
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
    refreshes: Int,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean,
    lead: (@Composable () -> Unit)?
) {
    val list = rememberPagedItems<DiscoveryEntity>("channel-tab", repository, id, tab, refreshes, key = { it.id }) { cursor ->
        repository.publicChannelContent(id, tab, cursor).let { it.items to it.cursor }
    }
    val type = when (tab) {
        "playlists" -> "playlist"
        "shorts" -> "short"
        "community" -> "post"
        else -> "video"
    }
    val visible = list.items.filterNot { it.isBlockedBy(isBlocked) }
    val language = currentLocale().language
    LazyVerticalGrid(
        columns = if (type == "short") ShortsColumns else GridCells.Adaptive(240.dp),
        modifier = Modifier.testTag("channel-$tab"),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (lead != null) item(key = "live-now", span = { GridItemSpan(maxLineSpan) }) { lead() }
        items(visible, key = { it.id }) { entity ->
            if (type == "short") {
                ShortCard(entity.card(language), onClick = { onOpen(type, entity.id) })
            } else {
                DiscoveryCard(entity, type) { onOpen(type, entity.id) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            when {
                list.isLoading -> CircularProgressIndicator(Modifier.padding(16.dp))
                list.hasFailed -> CollectionRetry(list::retry)
                list.hasMore -> Button(list::more, Modifier.padding(16.dp)) { Text(stringResource(R.string.discovery_more)) }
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
    if (section.type == COLLABORATIONS_SECTION) {
        collaborationItems(section, content, onOpen, isBlocked)
        return
    }
    val spotlight = content.spotlight?.let { listOfNotNull(it.trailer ?: it.returning) }.orEmpty()
    val videos = (spotlight + content.videos).distinctBy { it.id }.filterNot { it.isBlockedBy(isBlocked) }
    val channels = content.channels.filterNot { isBlocked(it.id, it.name) }
    val other = listOf(
        "playlist" to (listOfNotNull(content.playlist) + content.playlists),
        "channel" to channels,
        "post" to content.posts
    ).map { (type, items) -> type to items.filterNot { it.isBlockedBy(isBlocked) } }
    if (videos.isEmpty() && content.streams.isEmpty() && other.all { it.second.isEmpty() }) return
    item(key = section.id) {
        val title = section.title?.trim()?.takeUnless { it.isEmpty() || GENERIC_SECTION.matches(it) }
            ?: stringResource(sectionTitle(section))
        Column {
            if (videos.isEmpty()) {
                SectionHeader(title)
            } else {
                SectionVideos(title, videos, isShorts = section.type == "shorts", onOpen)
            }
            SectionStreams(content.streams, onOpen)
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
                        ) { item -> DiscoveryCard(item, type, modifier = Modifier.width(224.dp)) { onOpen(type, item.id) } }
                    }
                }
            }
        }
    }
}

/** A section's videos in a row: tall cards when they are all Shorts. */
@Composable
private fun SectionVideos(title: String, videos: List<DiscoveryEntity>, isShorts: Boolean, onOpen: (String, String) -> Unit) {
    val language = currentLocale().language
    val shorts = videos.filter { isShorts || it.isShort }.map { it.id }.toSet()
    VideoRail(
        title,
        videos.map { it.card(language) },
        onItemClick = { onOpen(if (it.id in shorts) "short" else "video", it.id) },
        cardWidth = 256.dp,
        isShorts = isShorts
    )
}

/** What a channel is credited on, without what a blocked channel is on. */
private data class Credited(val videos: List<DiscoveryEntity>, val streams: List<LiveStream>) {
    fun isEmpty() = videos.isEmpty() && streams.isEmpty()
}

private fun PublicChannelSectionContent.credited(isBlocked: (String?, String?) -> Boolean) = Credited(
    videos.distinctBy { it.id }.filterNot { it.isBlockedBy(isBlocked) },
    streams.distinctBy { it.id }.filterNot { anyBlocked(it.channelId, it.channelName, it.collaborators, isBlocked) }
)

/** Other channels' videos and recordings this channel is credited on, in one row, newest first. */
private fun LazyListScope.collaborationItems(
    section: PublicChannelSection,
    content: PublicChannelSectionContent,
    onOpen: (String, String) -> Unit,
    isBlocked: (String?, String?) -> Boolean
) {
    val credited = content.credited(isBlocked)
    if (credited.isEmpty()) return
    val (videos, streams) = credited
    item(key = section.id) {
        val language = currentLocale().language
        val types = videos.associate { it.id to if (it.isShort == true) "short" else "video" } + streams.associate { it.id to "live" }
        val cards = (videos.map { it.card(language) } + streams.map { it.card(language) })
            .sortedByDescending { AunFormat.parseInstant(it.publishedAt) ?: Instant.EPOCH }
        // The server's own word for the type comes in the request's language, with every language beside it
        val title = section.title?.trim()
            ?.takeUnless { it.isEmpty() || GENERIC_SECTION.matches(it) || it in section.titleLocalized.values }
            ?: stringResource(sectionTitle(section))
        VideoRail(title, cards, onItemClick = { card -> onOpen(types[card.id] ?: "video", card.id) }, cardWidth = 256.dp)
    }
}

/** A recording among videos: the same card, with the day it was on. */
private fun LiveStream.card(language: String) = VideoCardData(
    id,
    title,
    thumbnailUrl,
    durationSeconds = null,
    channelName = channelName,
    views = null,
    publishedAt = (endedAt ?: startedAt)?.toString(),
    credit = creditChannels(language)
)

/** The live streams of a channel's section, each with its picture and a badge or start time. */
@Composable
private fun SectionStreams(streams: List<LiveStream>, onOpen: (String, String) -> Unit) {
    if (streams.isEmpty()) return
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp)
    ) {
        items(streams.distinctBy { it.id }, key = { it.id }) { stream ->
            LiveCard(stream, onClick = { onOpen("live", stream.id) }, width = 256.dp, showsChannel = false)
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
    val result by rememberKeptAnswer("playlist", repository, id, attempt) { readPublic { repository.publicPlaylist(id) } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(240.dp),
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val data = result?.getOrNull()
        if (data == null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (result == null) CircularProgressIndicator(Modifier.padding(16.dp)) else CollectionRetry { attempt++ }
            }
        } else {
            val videos = data.videos.filterNot { it.isBlockedBy(isBlocked) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        data.playlist.label(language),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val count = data.playlist.videosCount ?: videos.size.toLong()
                    if (count > 0) {
                        Text(
                            countLabel(R.plurals.explore_video_count, count),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val description = data.playlist.descriptionLocalized[language] ?: data.playlist.description
                    description?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            items(videos.mapIndexed { index, video -> index to video }, key = { (index, video) -> "$index:${video.id}" }) { (_, video) ->
                DiscoveryCard(video.toEntity(), "video", channelAvatar = false) { onVideo(video.id) }
            }
            if (videos.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Text(stringResource(R.string.discovery_empty), Modifier.padding(16.dp)) }
            }
        }
    }
}

private fun net.alummahnow.core.bridge.model.VideoSummary.toEntity() = DiscoveryEntity(
    id,
    title = title.fallback,
    titleLocalized = title.translations,
    duration = durationSeconds?.toDouble(),
    thumbnailUrl = thumbnailUrl,
    views = views,
    dateCreated = publishedAt,
    channelId = channelId,
    channelName = channelName,
    channelNameLocalized = localizedChannelName?.translations.orEmpty(),
    channelAvatarUrl = channelAvatarUrl,
    collaborators = collaborators
)

private fun LazyListScope.entityRows(items: List<DiscoveryEntity>, type: String, onOpen: (String, String) -> Unit) {
    items(items, key = {
        it.id
    }) { entity ->
        DiscoveryCard(entity, type, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { onOpen(type, entity.id) }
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

private fun PublicChannelSectionContent.hasItems() =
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
    views,
    shownDate,
    credit(language).forCard()
)

private fun sectionTitle(section: PublicChannelSection): Int = when (section.type) {
    "channel_spotlight", "featured_videos" -> R.string.collection_featured
    "recent_uploads" -> R.string.collection_uploads
    "popular_uploads" -> R.string.collection_popular
    "shorts" -> if (section.sort == "popular") R.string.collection_popular_shorts else R.string.collection_shorts
    "live_streams" -> if (section.liveFilter == "past") R.string.collection_past_live else R.string.collection_live
    "liked_videos" -> R.string.collection_liked
    "single_playlist", "multiple_playlists", "created_playlists" -> R.string.discovery_playlists
    "collaborations" -> R.string.collection_collaborations
    "featured_channels", "subscribed_channels" -> R.string.discovery_channels
    "community_posts" -> R.string.discovery_posts
    else -> R.string.discovery_videos
}

private const val COLLABORATIONS_SECTION = "collaborations"
private val GENERIC_SECTION = Regex("[a-z_]+ section")
