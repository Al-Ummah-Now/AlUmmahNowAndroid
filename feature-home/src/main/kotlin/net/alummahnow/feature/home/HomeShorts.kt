package net.alummahnow.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.design.components.SectionHeader
import net.alummahnow.design.components.ShortCard
import net.alummahnow.design.components.ShortCardPlaceholder
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens

/**
 * Home's one row of Shorts (wiki AUN-FEED-RANKING §10): the newest, in the order the Shorts player goes on in. With
 * fewer than four to show, or when they could not be read, there is no row, no gap and no message. After [goodUntil]
 * the addresses of its pictures stop working.
 */
data class HomeShorts(
    val isLoading: Boolean = false,
    val videos: List<VideoSummary> = emptyList(),
    val goodUntil: Instant? = null
) {
    /** Tall placeholders stand in only for the first answer: a refresh keeps the row. */
    internal val isWaiting get() = isLoading && videos.isEmpty()
    internal val isShown get() = isWaiting || videos.size >= LEAST

    companion object {
        /** Counted after blocked channels are taken out. */
        const val LEAST = 4
        const val MOST = 12
    }
}

/** The row's sizes in the spec. The width of a picture follows from its height. */
enum class ShortsRowSize(pictureHeight: Dp, internal val gap: Dp, internal val heading: TextUnit, internal val title: TextUnit) {
    PHONE(262.dp, 12.dp, 18.sp, 13.sp),
    TABLET(290.dp, 14.dp, 18.sp, 14.sp),
    TV(254.dp, 18.dp, 19.sp, 14.sp);

    internal val cardWidth = pictureHeight * 9 / 16
}

/** Where the row was left, for a TV: the card that was opened has the focus again after Back. */
class ShortsRowPlace(internal val row: LazyListState = LazyListState()) {
    var openedId: String? = null
}

/** The row's place is after the first row of videos, or after the featured video when Home has no rows. */
fun LazyListScope.homeShorts(
    shorts: HomeShorts,
    size: ShortsRowSize,
    onShort: (String) -> Unit,
    onSeeAll: () -> Unit,
    place: ShortsRowPlace? = null
) {
    if (shorts.isShown) item(key = "home-shorts") { ShortsRow(shorts, size, onShort, onSeeAll, place) }
}

/** Reads the row again when its pictures are about to stop working, also after a long time away. */
@Composable
fun KeepShortsFresh(shorts: HomeShorts, onStale: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, shorts.goodUntil) {
        val end = shorts.goodUntil ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(Duration.between(Instant.now(), end).toMillis().coerceAtLeast(0))
            onStale()
        }
    }
}

@Composable
private fun ShortsRow(
    shorts: HomeShorts,
    size: ShortsRowSize,
    onShort: (String) -> Unit,
    onSeeAll: () -> Unit,
    place: ShortsRowPlace?
) {
    val locale = currentLocale()
    val opened = remember { FocusRequester() }
    // A card that is no longer in the row leaves the focus to the first one
    val returnTo = place?.openedId?.let { id -> (shorts.videos.find { it.id == id } ?: shorts.videos.firstOrNull())?.id }
    Column(Modifier.padding(vertical = FanousTokens.Spacing.sm).testTag("home-shorts")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionHeader(stringResource(R.string.home_shorts), Modifier.weight(1f), size = size.heading)
            val said = stringResource(R.string.home_shorts_all_cd)
            TextButton(onSeeAll, Modifier.padding(end = FanousTokens.Spacing.xs).testTag("home-shorts-all")) {
                Text(stringResource(R.string.home_shorts_all), Modifier.semantics { contentDescription = said })
            }
        }
        LazyRow(
            Modifier.testTag("home-shorts-row"),
            state = place?.row ?: rememberLazyListState(),
            contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(size.gap),
            userScrollEnabled = !shorts.isWaiting
        ) {
            if (shorts.isWaiting) {
                items(HomeShorts.LEAST) { ShortCardPlaceholder(size.cardWidth, size.title) }
            } else {
                items(shorts.videos.take(HomeShorts.MOST), key = { it.id }) { short ->
                    val isOpened = short.id == returnTo
                    ShortCard(
                        short.toCard(locale),
                        onClick = {
                            place?.openedId = short.id
                            onShort(short.id)
                        },
                        modifier = if (isOpened) Modifier.focusRequester(opened) else Modifier,
                        width = size.cardWidth,
                        saysChannel = true,
                        titleSize = size.title
                    )
                    if (isOpened) {
                        LaunchedEffect(Unit) {
                            opened.requestFocus()
                            place?.openedId = null
                        }
                    }
                }
            }
        }
    }
}
