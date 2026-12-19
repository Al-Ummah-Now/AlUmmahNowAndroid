package net.alummahnow.feature.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.core.bridge.links.ShortLinks
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousChip
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.durationLabel
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/** The website's share and embed addresses (`lib/embed/snippets.ts`), for the watch page's share sheet. */
object ShareLinks {
    /** The fixed 16:9 embed sizes the website offers, in its order. */
    val EMBED_SIZES = listOf(560 to 315, 640 to 360, 853 to 480, 1280 to 720)
    private const val IFRAME_ALLOW = "autoplay; fullscreen; picture-in-picture; encrypted-media"

    private fun trim(host: String) = host.trimEnd('/')

    /** JavaScript's `encodeURIComponent`, which the website's links use. */
    fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")
        .replace("+", "%20")
        .replace("%21", "!")
        .replace("%27", "'")
        .replace("%28", "(")
        .replace("%29", ")")
        .replace("%7E", "~")

    /** `/{lang}/video/{id}`, with the public playlist and `?t=` as the website builds it. */
    fun watchPageUrl(host: String, language: String, videoId: String, startSeconds: Long, list: ShortLinks.PublicPlaylist?): String {
        val query = buildList {
            list?.let { l ->
                add("list=" + encode(l.id))
                l.index?.takeIf { it >= 0 }?.let { add("index=$it") }
            }
            if (startSeconds > 0) add("t=$startSeconds")
        }
        val base = "${trim(host)}/$language/video/${encode(videoId)}"
        return if (query.isEmpty()) base else base + "?" + query.joinToString("&")
    }

    fun embedUrl(host: String, videoId: String, startSeconds: Long, language: String): String {
        val query = buildList {
            if (startSeconds > 0) add("start=$startSeconds")
            if (language == "ar") add("lang=ar")
        }
        val base = "${trim(host)}/embed/v/${encode(videoId)}"
        return if (query.isEmpty()) base else base + "?" + query.joinToString("&")
    }

    fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    fun iframe(src: String, width: Int, height: Int, title: String): String =
        "<iframe src=\"${escape(src)}\" width=\"$width\" height=\"$height\" " +
            "title=\"${escape(title)}\" frameborder=\"0\" loading=\"lazy\" allow=\"$IFRAME_ALLOW\" allowfullscreen " +
            "referrerpolicy=\"strict-origin-when-cross-origin\"></iframe>"

    fun responsive(src: String, title: String): String =
        "<div style=\"position:relative;width:100%;aspect-ratio:16/9\">" +
            "<iframe src=\"${escape(src)}\" style=\"position:absolute;inset:0;width:100%;height:100%;border:0\" " +
            "title=\"${escape(title)}\" loading=\"lazy\" allow=\"$IFRAME_ALLOW\" allowfullscreen " +
            "referrerpolicy=\"strict-origin-when-cross-origin\"></iframe></div>"

    /** The X player-card variant of a watch page (`?card=player`). */
    fun xPlayerUrl(pageUrl: String): String = pageUrl + (if ('?' in pageUrl) "&" else "?") + "card=player"

    /** The website's share buttons, in its order: WhatsApp, Telegram, X, Facebook, Email. */
    fun targets(url: String, title: String, xUrl: String = url): List<Pair<ShareTarget, String>> {
        val u = encode(url)
        val t = encode(title)
        return listOf(
            ShareTarget.WHATSAPP to "https://wa.me/?text=" + encode("$title $url"),
            ShareTarget.TELEGRAM to "https://t.me/share/url?url=$u&text=$t",
            ShareTarget.X to "https://x.com/intent/post?url=${encode(xUrl)}&text=$t",
            ShareTarget.FACEBOOK to "https://www.facebook.com/sharer/sharer.php?u=$u",
            ShareTarget.EMAIL to "mailto:?subject=$t&body=$u"
        )
    }
}

enum class ShareTarget(val label: Int) {
    WHATSAPP(R.string.watch_share_whatsapp),
    TELEGRAM(R.string.watch_share_telegram),
    X(R.string.watch_share_x),
    FACEBOOK(R.string.watch_share_facebook),
    EMAIL(R.string.watch_share_email)
}

/**
 * The website's Share dialog (`ShareDialog.tsx`) as a sheet: the short link with Copy, "Start at {time}" once the
 * video has played a second, the share buttons and the device's share sheet, and the embed code in the website's
 * sizes. [positionSeconds] is where the player was when Share was pressed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchShareSheet(
    video: VideoDetail,
    siteOrigin: String,
    positionSeconds: Long,
    list: ShortLinks.PublicPlaylist?,
    onCopy: (label: String, text: String) -> Unit,
    onShareSheet: (title: String, url: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val locale = currentLocale()
    val language = if (locale.language == "ar") "ar" else "en"
    val title = video.summary.title.resolve(locale)
    var atTime by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf<Int?>(0) }
    var copied by remember { mutableStateOf<String?>(null) }
    val start = if (atTime && positionSeconds >= 1) positionSeconds else 0L
    val page = ShareLinks.watchPageUrl(siteOrigin, language, video.id, start, list)
    val link = ShortLinks.shareUrl(
        ShortLinks.Target(ShortLinks.Kind.VIDEO, video.id),
        siteOrigin,
        page,
        language,
        isPrivate = false,
        startSeconds = start.takeIf { it > 0 },
        playlist = list
    ) ?: page
    val frameTitle = title.ifBlank { stringResource(R.string.watch_share_frame_title) }
    val src = ShareLinks.embedUrl(siteOrigin, video.id, start, language)
    val snippet = size?.let { i -> ShareLinks.EMBED_SIZES[i].let { (w, h) -> ShareLinks.iframe(src, w, h, frameTitle) } }
        ?: ShareLinks.responsive(src, frameTitle)
    val f = LocalFanous.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
                .testTag("share-dialog"),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            Column {
                Text(
                    stringResource(R.string.watch_share_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                    color = f.colors.textSecondary.color,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            CodeBox(link, Modifier.testTag("share-link"))
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                FanousButton(
                    stringResource(if (copied == "link") R.string.watch_share_copied else R.string.watch_copy_link),
                    onClick = {
                        onCopy(title, link)
                        copied = "link"
                    },
                    kind = FanousButtonKind.Primary,
                    icon = if (copied == "link") Icons.Filled.Check else Icons.Outlined.ContentCopy,
                    modifier = Modifier.testTag("share-copy-link")
                )
                FanousButton(
                    stringResource(R.string.watch_share_more),
                    onClick = { onShareSheet(title, link) },
                    kind = FanousButtonKind.Secondary,
                    modifier = Modifier.testTag("share-system")
                )
            }
            if (positionSeconds >= 1) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = atTime, role = Role.Checkbox, onValueChange = { atTime = it })
                        .testTag("share-at-time"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = atTime, onCheckedChange = null)
                    Text(
                        aunString(R.string.watch_share_start_at, durationLabel(positionSeconds)),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = FanousTokens.Spacing.sm)
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Text(stringResource(R.string.watch_share_via), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    ShareLinks.targets(link, title, ShareLinks.xPlayerUrl(page)).forEach { (target, href) ->
                        FanousChip(stringResource(target.label), selected = false, onClick = { onOpenUrl(href) })
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)) {
                Text(stringResource(R.string.watch_share_embed), style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
                ) {
                    ShareLinks.EMBED_SIZES.forEachIndexed { i, (w, h) ->
                        FanousChip(
                            aunString(
                                R.string.watch_share_size,
                                AunFormat.number(w.toLong(), locale, grouping = false),
                                AunFormat.number(h.toLong(), locale, grouping = false)
                            ),
                            selected = size == i,
                            onClick = { size = i }
                        )
                    }
                    FanousChip(
                        stringResource(R.string.watch_share_responsive),
                        selected = size == null,
                        onClick = { size = null },
                        modifier = Modifier.testTag("share-size-responsive")
                    )
                }
                CodeBox(snippet, Modifier.testTag("share-embed-code"), mono = true)
                FanousButton(
                    stringResource(if (copied == "embed") R.string.watch_share_copied else R.string.watch_share_copy_embed),
                    onClick = {
                        onCopy(title, snippet)
                        copied = "embed"
                    },
                    kind = FanousButtonKind.Secondary,
                    icon = if (copied == "embed") Icons.Filled.Check else Icons.Outlined.ContentCopy,
                    modifier = Modifier.testTag("share-copy-embed")
                )
            }
        }
    }
}

/** Read-only text that is always left to right (an address or code), selectable by Copy beside it. */
@Composable
private fun CodeBox(text: String, modifier: Modifier = Modifier, mono: Boolean = false) {
    val f = LocalFanous.current
    androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text,
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (mono) EMBED_LINES else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier
                .fillMaxWidth()
                .background(f.colors.surface.color, MaterialTheme.shapes.small)
                .border(1.dp, f.colors.divider.color, MaterialTheme.shapes.small)
                .clickable(enabled = false) {}
                .padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

private const val EMBED_LINES = 4

/** Where the shared player is in [video], in whole seconds (0 when another video is loaded). */
internal fun sharePosition(video: VideoDetail, player: androidx.media3.common.Player?): Long =
    player?.takeIf { it.currentMediaItem?.mediaId == video.id }?.currentPosition?.div(MS_PER_S)?.coerceAtLeast(0) ?: 0L

private const val MS_PER_S = 1_000L
