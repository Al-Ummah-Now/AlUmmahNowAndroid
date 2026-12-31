package net.alummahnow.feature.viewer.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.catalog.DiscoveryEntity
import net.alummahnow.design.components.FitImage
import net.alummahnow.design.components.VideoCardText
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.countLabel
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.titleAtStart
import net.alummahnow.design.format.videoCardMeta
import net.alummahnow.design.format.viewerViewsLabel
import net.alummahnow.feature.viewer.R

@Composable
internal fun DiscoveryCard(
    entity: DiscoveryEntity,
    type: String,
    channel: DiscoveryEntity? = null,
    modifier: Modifier = Modifier,
    /** Lists whose videos carry no channel picture (a playlist's videos) leave the avatar out, as the website does. */
    channelAvatar: Boolean = true,
    onOpen: () -> Unit
) {
    val locale = currentLocale()
    val title = entity.label(locale.language)
    val channelName = entity.channelNameLocalized[locale.language]
        ?: channel?.label(locale.language) ?: entity.channelName
    val playlist = type == "playlist"
    Surface(onClick = onOpen, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (type) {
                "post" -> entity.picture?.let {
                    AsyncImage(
                        it,
                        null,
                        Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(MaterialTheme.shapes.medium)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop
                    )
                }
                "channel" -> Box(
                    Modifier.fillMaxWidth().aspectRatio(2.4f).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) { DiscoveryAvatar(entity.avatarUrl, title, Modifier.size(72.dp)) }
                "video", "short", "playlist" -> Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(MaterialTheme.shapes.medium)
                ) {
                    if (playlist) {
                        Box(
                            Modifier.fillMaxSize().padding(horizontal = 12.dp)
                                .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.outlineVariant)
                        )
                    }
                    Box(
                        Modifier.matchParentSize().padding(top = if (playlist) 8.dp else 0.dp)
                            .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        (entity.thumbnailUrl ?: entity.cover?.thumbnailUrl)?.let { FitImage(it, Modifier.fillMaxSize()) }
                    }
                    val badge = when {
                        playlist -> entity.videosCount?.takeIf { it > 0 }?.let { countLabel(R.plurals.explore_video_count, it) }
                        type == "short" -> stringResource(R.string.discovery_shorts)
                        else -> entity.duration?.takeIf { it > 0 }?.let { durationLabel(it.toLong()) }
                    }
                    badge?.let {
                        Text(
                            it,
                            Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                .background(Color.Black.copy(alpha = .82f), MaterialTheme.shapes.extraSmall)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val credit = entity.credit(locale.language, channel).forCard()
                // Two channels or more stand together on the card's channel line.
                val showsAvatar = channelAvatar && credit.isEmpty() && type in listOf("video", "short", "post")
                if (showsAvatar && channelName != null) {
                    DiscoveryAvatar(entity.channelAvatarUrl ?: channel?.avatarUrl, channelName, Modifier.size(34.dp))
                }
                if (type in VIDEO_TYPES) {
                    VideoCardText(title, channelName, videoCardMeta(entity.views, entity.shownDate), credit = credit)
                } else {
                    DiscoveryText(entity, type, title, channelName)
                }
            }
        }
    }
}

/** The text of a card that is not a video: a channel, a playlist or a post. */
@Composable
private fun DiscoveryText(entity: DiscoveryEntity, type: String, title: String, channelName: String?) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall.titleAtStart(),
            maxLines = if (type == "post") 4 else 2,
            overflow = TextOverflow.Ellipsis
        )
        val details = if (type == "channel") {
            joinMeta(
                entity.handle?.let { "@$it" },
                entity.subscribersCount?.takeIf { it > 0 }?.let {
                    countLabel(R.plurals.collection_subscriber_count, it)
                }
            )
        } else {
            joinMeta(channelName, viewerViewsLabel(entity.views), relativeTimeLabel(entity.shownDate))
        }
        if (details.isNotEmpty()) {
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun DiscoveryAvatar(url: String?, name: String, modifier: Modifier, initialStyle: TextStyle = LocalTextStyle.current) {
    // The picture that did not load; another one is tried
    var failed by remember { mutableStateOf<String?>(null) }
    Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        if (url.isNullOrBlank() || url == failed) {
            Text(avatarInitial(name), color = MaterialTheme.colorScheme.onSecondaryContainer, style = initialStyle)
        } else {
            AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, onError = { failed = url })
        }
    }
}

/** Cards that show a video. They always sit in a row or a grid, so they keep [VideoCardText]'s even height. */
private val VIDEO_TYPES = setOf("video", "short")
