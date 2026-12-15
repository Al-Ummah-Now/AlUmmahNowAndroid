package net.alummahnow.feature.playlistsuggest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * "3 suggested playlists · Review" above Studio › Playlists when open suggestions exist; nothing otherwise (also when
 * the list fails to load: the banner is a shortcut, never an error). [refreshKey] reloads it.
 */
@Composable
fun SuggestedPlaylistsBanner(
    repository: PlaylistSuggestRepository,
    channelId: String,
    onReview: () -> Unit,
    refreshKey: Any? = null,
    modifier: Modifier = Modifier
) {
    var count by remember(channelId) { mutableStateOf(0L) }
    LaunchedEffect(channelId, repository, refreshKey) {
        count = runCatching { repository.list(channelId, limit = BANNER_LIMIT).items.size.toLong() }
            .onFailure { e ->
                if (e is CancellationException) throw e
                // The banner is a hint: on any failure it just stays hidden.
                AunLog.w("playlist-suggest", "banner count failed", "type" to e.javaClass.simpleName)
            }
            .getOrDefault(0L)
    }
    if (count > 0) SuggestedBannerContent(count, onReview, modifier)
}

@Composable
fun SuggestedBannerContent(count: Long, onReview: () -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFanous.current
    val quantity = count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val label = if (count >=
        1_000
    ) {
        aunPlural(R.plurals.pls_banner, quantity, compactCount(count))
    } else {
        aunPlural(R.plurals.pls_banner, quantity, quantity)
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .fanousMaterial(FanousMaterialKind.Raised, RoundedCornerShape(FanousTokens.Radius.lg))
            .clickable(role = Role.Button, onClick = onReview)
            .padding(horizontal = FanousTokens.Spacing.md, vertical = FanousTokens.Spacing.sm)
            .testTag("suggested-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = f.colors.primary.color)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = f.colors.textPrimary.color,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.pls_banner_review),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (f.dark) f.colors.primaryHover.color else f.colors.link.color,
            modifier = Modifier.padding(start = FanousTokens.Spacing.sm)
        )
    }
}

/** The list route's largest page: the banner counts up to this many open suggestions. */
private const val BANNER_LIMIT = 50
