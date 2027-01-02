package net.alummahnow.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import java.util.Locale
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.model.credit
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.CreditChannel
import net.alummahnow.design.components.FanousCard
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.NotificationCountBadge
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.VideoCard
import net.alummahnow.design.components.VideoCardData
import net.alummahnow.design.components.VideoRail
import net.alummahnow.design.format.badgeCap9Label
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens

/** The key of the ad's row in Home's list. */
private const val HOME_AD = "home-ad"

/** Card widths for horizontal rails, including live content. */
@Composable
internal fun railCardWidth(): Dp {
    val size = currentWindowAdaptiveInfo().windowSizeClass
    return when {
        size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND) -> 320.dp
        size.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) -> 290.dp
        else -> 260.dp
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onVideoClick: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Between the header and the rails: what is live (feature-live). Draws nothing when there is none. */
    liveRail: @Composable (cardWidth: Dp) -> Unit = {},
    hasLive: Boolean = false,
    /** There was something to show, and all of it is from channels blocked on this device. */
    allBlocked: Boolean = false,
    notificationBadgeCount: Int = 0,
    onOpenNotifications: (() -> Unit)? = null,
    onOpenEvents: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    /** The header's account control (the web's: "Sign in", or the signed-in avatar), last in the row. */
    accountControl: @Composable () -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    timeline: VideoFeedState? = null,
    timelineVideos: List<VideoSummary> = emptyList(),
    yourLibrary: (@Composable () -> Unit)? = null,
    shorts: HomeShorts = HomeShorts(),
    onShort: (String) -> Unit = onVideoClick,
    onAllShorts: () -> Unit = {},
    /** One of our own ads, in a row of its own after the Shorts row. Gets the page's list and the row's key in it. */
    ad: (@Composable (list: LazyListState, key: Any) -> (@Composable () -> Unit))? = null,
    /** After the rows and before the newest videos: the way to Explore. */
    exploreLink: (@Composable () -> Unit)? = null,
    onOpenUpload: (() -> Unit)? = null
) {
    // All of Home, also the videos under the rows
    val refresh = {
        onRetry()
        timeline?.refresh()
        Unit
    }
    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (state) {
            HomeUiState.Loading -> {
                if (onOpenSearch == null) {
                    FullScreenLoading()
                } else {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                        HomeHeader(onOpenSettings, accountControl = accountControl, onOpenSearch = onOpenSearch)
                        FullScreenLoading()
                    }
                }
            }
            is HomeUiState.Error -> HomeError(stringResource(state.kind.message), refresh, onOpenSettings, accountControl, onOpenSearch)
            is HomeUiState.Content -> PullToRefreshBox(state.isRefreshing || timeline?.isRefreshing == true, refresh) {
                val locale = currentLocale()
                val cardWidth = railCardWidth()
                BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                    val columns = if (maxWidth >= 600.dp) (maxWidth / 360.dp).toInt().coerceAtLeast(2) else 1
                    val firstRow = state.rails.firstRowOfVideos()
                    val list = rememberLazyListState()
                    val adRow = ad?.invoke(list, HOME_AD)
                    val shortsRow: LazyListScope.() -> Unit = {
                        val size = if (columns > 1) ShortsRowSize.TABLET else ShortsRowSize.PHONE
                        homeShorts(shorts, size, onShort, onSeeAll = onAllShorts)
                        adRow?.let { item(key = HOME_AD) { it() } }
                    }
                    LazyColumn(Modifier.fillMaxSize().testTag("home-list"), list) {
                        item(key = "header") {
                            HomeHeader(
                                onOpenSettings = onOpenSettings,
                                notificationBadgeCount = notificationBadgeCount,
                                onOpenNotifications = onOpenNotifications,
                                onOpenEvents = onOpenEvents,
                                onOpenLibrary = onOpenLibrary,
                                accountControl = accountControl,
                                onOpenSearch = onOpenSearch,
                                onOpenUpload = onOpenUpload
                            )
                        }
                        timelineVideos.firstOrNull()?.let { featured ->
                            item(key = "home-featured") {
                                VideoCard(
                                    featured.toCard(locale),
                                    { onVideoClick(featured.id) },
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    width = null
                                )
                            }
                        }
                        if (firstRow == null && timelineVideos.isNotEmpty()) shortsRow()
                        item(key = "live") { liveRail(cardWidth) }
                        val noRailsOrLive = state.rails.isEmpty() && !hasLive
                        val showBlockedNotice = allBlocked && timelineVideos.isEmpty()
                        if (noRailsOrLive && (timeline == null || showBlockedNotice)) {
                            item(key = "empty") {
                                Box(
                                    Modifier.fillMaxWidth().padding(FanousTokens.Spacing.xl),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        stringResource(if (allBlocked) R.string.home_all_blocked else R.string.home_empty),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else {
                            state.rails.forEach { rail ->
                                if (columns > 1) {
                                    tabletRail(
                                        rail,
                                        locale,
                                        columns,
                                        onVideoClick,
                                        afterFirstLine = if (rail === firstRow) shortsRow else null
                                    )
                                } else {
                                    item(key = rail.key) {
                                        VideoRail(
                                            title = rail.displayTitle(locale),
                                            items = rail.videos.map { it.toCard(locale) },
                                            onItemClick = { onVideoClick(it.id) },
                                            cardWidth = cardWidth
                                        )
                                    }
                                    if (rail === firstRow) shortsRow()
                                }
                            }
                        }
                        yourLibrary?.let { item(key = "home-library") { it() } }
                        exploreLink?.let { item(key = "home-explore") { it() } }
                        timeline?.let {
                            videoFeed(
                                it,
                                timelineVideos,
                                R.string.feed_latest,
                                onVideoClick,
                                R.string.home_empty.takeUnless {
                                    allBlocked
                                },
                                columns
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.tabletRail(
    rail: Rail,
    locale: Locale,
    columns: Int,
    onVideoClick: (String) -> Unit,
    /** Near the top, as in the design: a rail is many lines here, and Shorts come after its first. */
    afterFirstLine: (LazyListScope.() -> Unit)? = null
) {
    item(key = "${rail.key}-title") { SectionHeader(rail.displayTitle(locale)) }
    val lines = rail.videos.chunked(columns)
    tabletLines(rail, if (afterFirstLine == null) lines else lines.take(1), locale, columns, onVideoClick)
    if (afterFirstLine != null) {
        afterFirstLine()
        tabletLines(rail, lines.drop(1), locale, columns, onVideoClick)
    }
}

private fun LazyListScope.tabletLines(
    rail: Rail,
    lines: List<List<VideoSummary>>,
    locale: Locale,
    columns: Int,
    onVideoClick: (String) -> Unit
) {
    items(lines, key = { "${rail.key}-${it.first().id}" }) { row ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            row.forEach { video ->
                VideoCard(video.toCard(locale), { onVideoClick(video.id) }, Modifier.weight(1f), width = null)
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun HomeError(
    message: String,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)?,
    accountControl: @Composable () -> Unit,
    onOpenSearch: (() -> Unit)?
) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
        HomeHeader(onOpenSettings, accountControl = accountControl, onOpenSearch = onOpenSearch)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(FanousTokens.Spacing.lg),
            contentAlignment = Alignment.Center
        ) {
            FanousCard(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                actions = { Button(onClick = onRetry) { Text(stringResource(DesignR.string.aun_retry)) } }
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(message, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    onOpenSettings: (() -> Unit)?,
    notificationBadgeCount: Int = 0,
    onOpenNotifications: (() -> Unit)? = null,
    onOpenEvents: (() -> Unit)? = null,
    onOpenLibrary: (() -> Unit)? = null,
    accountControl: @Composable () -> Unit = {},
    onOpenSearch: (() -> Unit)? = null,
    onOpenUpload: (() -> Unit)? = null
) {
    HomeBrandRow(Modifier.padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)) {
        if (onOpenSearch != null) {
            IconButton(onClick = onOpenSearch) {
                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.home_search))
            }
        }
        if (onOpenUpload != null) {
            IconButton(onClick = onOpenUpload) {
                Icon(Icons.Filled.FileUpload, contentDescription = stringResource(R.string.home_upload))
            }
        }
        if (onOpenLibrary != null) {
            IconButton(onClick = onOpenLibrary) {
                Icon(
                    Icons.Filled.VideoLibrary,
                    contentDescription = stringResource(R.string.home_library_cd),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
        if (onOpenEvents != null) {
            IconButton(onClick = onOpenEvents) {
                Icon(
                    Icons.Filled.CalendarMonth,
                    contentDescription = stringResource(DesignR.string.aun_events),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
        if (onOpenNotifications != null) {
            val badgeText = badgeCap9Label(notificationBadgeCount)
            IconButton(onClick = onOpenNotifications) {
                BadgedBox(
                    badge = {
                        if (badgeText != null) {
                            NotificationCountBadge(badgeText)
                        }
                    }
                ) {
                    Icon(
                        Icons.Filled.Notifications,
                        contentDescription = stringResource(DesignR.string.aun_notifications),
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings) {
                Icon(
                    Icons.Filled.Tune,
                    contentDescription = stringResource(R.string.home_settings),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }
        accountControl()
    }
}

/** The row Shorts stand after: what the person was watching is not it. */
fun List<Rail>.firstRowOfVideos(): Rail? = firstOrNull { it.kind != RailKind.CONTINUE_WATCHING }

internal fun RailKind.titleRes(): Int = when (this) {
    RailKind.CONTINUE_WATCHING -> DesignR.string.aun_rail_continue
    RailKind.TRENDING -> DesignR.string.aun_rail_trending
    RailKind.RECOMMENDED -> DesignR.string.aun_rail_recommended
    RailKind.POPULAR -> DesignR.string.aun_rail_popular
    RailKind.RECENT -> DesignR.string.aun_rail_recent
    RailKind.CATEGORY -> DesignR.string.aun_rail_category
}

fun VideoSummary.toCard(locale: Locale) = VideoCardData(
    id = id,
    title = title.resolve(locale),
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    channelName = localizedChannelName?.resolve(locale) ?: channelName,
    views = views,
    publishedAt = publishedAt,
    credit = credit(locale.language)?.channels.orEmpty().map { CreditChannel(it.name, it.avatarUrl) }
)

@Composable
fun Rail.displayTitle(locale: Locale): String = categoryLabel?.resolve(locale) ?: stringResource(
    when (rankingLabel) {
        "trending_today" -> R.string.feed_trending_today
        "trending_this_week" -> R.string.feed_trending_week
        "trending_this_month" -> R.string.feed_trending_month
        "new_today" -> R.string.feed_new_today
        "new_this_week" -> R.string.feed_new_week
        "new_this_month" -> R.string.feed_new_month
        "latest" -> R.string.feed_latest
        "featured" -> R.string.feed_featured
        "popular" -> DesignR.string.aun_rail_popular
        else -> kind.titleRes()
    }
)
