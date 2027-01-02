package net.alummahnow.viewer.ads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.ads.AdCountEvent
import net.alummahnow.core.bridge.ads.AdItem
import net.alummahnow.core.bridge.safety.ViewerReportUrls
import net.alummahnow.design.components.FanousCardShape
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.titleAtStart
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.viewer.BuildConfig
import net.alummahnow.viewer.R

/** The ad's place in a page's list, for the pages' `ad` parameter; null in a build without ads. */
internal fun adRow(ad: PageAd?, openInBrowser: (String) -> Unit): (@Composable (LazyListState, Any) -> (@Composable () -> Unit))? {
    if (ad == null) return null
    return { list, key ->
        KeepPlaceSteady(ad, list, key)
        ({ AdRow(ad, openInBrowser) })
    }
}

/** Nothing, the card, or for a moment the room of a card that went. */
@Composable
private fun AdRow(page: PageAd, openInBrowser: (String) -> Unit) {
    var height by rememberSaveable { mutableIntStateOf(0) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val ad = page.shown
    if (ad != null && !page.mayDraw()) {
        LaunchedEffect(ad) { page.onTooOld() }
    } else if (ad != null) {
        Box(
            Modifier
                .onSizeChanged { height = it.height }
                .fillMaxWidth()
                .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md)
        ) {
            AdCard(
                ad,
                onShown = { page.count(AdCountEvent.SHOWN) },
                onOpen = {
                    openInBrowser(ad.linkUrl)
                    page.count(AdCountEvent.OPENED)
                },
                onReport = { openInBrowser(ViewerReportUrls.adUrl(ad.id, page.surface, page.language, BuildConfig.WEB_HOST)) },
                onHide = {
                    val next = focusAfter(view, CARD_TAG)
                    page.hide()
                    scope.launch { next() }
                }
            )
        }
    } else if (page.isRoomKept) {
        Spacer(Modifier.height(with(LocalDensity.current) { height.toDp() }).testTag("ad-room"))
    }
}

/**
 * One of our own ads: "Ad" and who it is from first, then the headline, a line and the sponsor's domain. Only the link
 * leaves the app, so a touch while scrolling opens nothing. No motion, sound or countdown.
 */
@Composable
internal fun AdCard(
    ad: AdItem,
    onShown: () -> Unit,
    onOpen: () -> Unit,
    onReport: () -> Unit,
    onHide: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isAboutOpen by rememberSaveable(ad.id) { mutableStateOf(false) }
    // The label is read before the picture, which stands first only to the eye
    Box(
        modifier
            .fillMaxWidth()
            .onceSeen(onShown)
            .fanousMaterial(FanousMaterialKind.Card, FanousCardShape)
            .semantics { isTraversalGroup = true }
            .testTag(CARD_TAG)
    ) {
        BoxWithConstraints(Modifier.padding(10.dp)) {
            val isWide = maxWidth >= 560.dp
            val isLargeText = LocalDensity.current.fontScale >= LARGE_TEXT
            when {
                isLargeText && !isWide -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.padding(end = MENU_ROOM)) { Label(ad.sponsor.name) }
                    Picture(ad, Modifier.fillMaxWidth(), WIDE)
                    Words(ad, onOpen, hasLabel = false)
                }
                isWide -> Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picture(ad, Modifier.width((this@BoxWithConstraints.maxWidth * 0.26f).coerceIn(200.dp, 300.dp)), WIDE)
                    Words(ad, onOpen, Modifier.weight(1f), isWide = true)
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Picture(ad, Modifier.width(if (this@BoxWithConstraints.maxWidth < 340.dp) 100.dp else 116.dp), 1f)
                    Words(ad, onOpen, Modifier.weight(1f))
                }
            }
        }
        Menu(
            Modifier.align(Alignment.TopEnd).semantics { traversalIndex = 2f },
            onAbout = { isAboutOpen = true },
            onReport = onReport,
            onHide = onHide
        )
    }
    if (isAboutOpen) {
        AboutAdDialog(
            ad,
            onReport = {
                isAboutOpen = false
                onReport()
            },
            onHide = {
                isAboutOpen = false
                onHide()
            },
            onDismiss = { isAboutOpen = false }
        )
    }
}

@Composable
private fun Picture(ad: AdItem, modifier: Modifier, ratio: Float) {
    AsyncImage(
        model = ad.imageUrl,
        contentDescription = ad.imageAlt,
        contentScale = ContentScale.Crop,
        // Its room is there whether the picture has come or not
        modifier = modifier
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { traversalIndex = 1f }
            .testTag("ad-picture")
    )
}

/** "Ad" and the sponsor, said as one: "Ad from Dalw Water Trust". */
@Composable
private fun Label(sponsor: String) {
    val colors = LocalFanous.current.colors
    val region = aunString(R.string.ad_from, isolate(sponsor))
    Row(
        Modifier.testTag("ad-label").clearAndSetSemantics { contentDescription = region },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.ad_label),
            Modifier
                .border(1.dp, colors.textSecondary.color, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 1.dp),
            color = colors.textPrimary.color,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            sponsor,
            color = colors.textPrimary.color,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium.titleAtStart(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Words(ad: AdItem, onOpen: () -> Unit, modifier: Modifier = Modifier, isWide: Boolean = false, hasLabel: Boolean = true) {
    val colors = LocalFanous.current.colors
    val besideMenu = if (hasLabel) Modifier.padding(end = MENU_ROOM) else Modifier
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (hasLabel) Box(besideMenu) { Label(ad.sponsor.name) }
        Text(
            ad.headline,
            besideMenu,
            color = colors.textPrimary.color,
            fontSize = if (isWide) 17.sp else 15.sp,
            lineHeight = if (isWide) 25.sp else 22.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall.titleAtStart()
        )
        ad.body?.let { line ->
            Text(
                line,
                color = colors.textSecondary.color,
                fontSize = if (isWide) 14.sp else 13.sp,
                lineHeight = if (isWide) 22.sp else 20.sp,
                style = MaterialTheme.typography.bodyMedium.titleAtStart(),
                // Two lines beside the small picture, as in the design; all of it where there is room
                maxLines = if (isWide || !hasLabel) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        OpenLink(ad.linkDomain, onOpen)
    }
}

/** "Open dalw.example ↗", the only part that leaves the app. The domain reads left to right in Arabic too. */
@Composable
private fun OpenLink(domain: String, onOpen: () -> Unit) {
    val ink = LocalFanous.current.colors.link.color
    Row(
        Modifier
            .clip(RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ad_open_browser), onClick = onOpen)
            .heightIn(min = 48.dp)
            .testTag("ad-link"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            val style = MaterialTheme.typography.labelLarge.copy(color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            val measurer = rememberTextMeasurer()
            val whole = linkLabel(domain)
            val label = remember(whole, style, constraints.maxWidth, measurer) {
                val room = Constraints(maxWidth = constraints.maxWidth)
                endThatFits(domain) { end ->
                    !measurer.measure(whole.replace(domain, end), style, maxLines = LINK_LINES, constraints = room).hasVisualOverflow
                }
            }
            Text(
                whole.replace(domain, label),
                // Cut only for the eye: TalkBack says all of it
                if (label == domain) Modifier else Modifier.semantics { contentDescription = whole },
                style = style,
                maxLines = LINK_LINES
            )
        }
        Icon(Icons.AutoMirrored.Filled.CallMade, contentDescription = null, tint = ink, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun linkLabel(domain: String): String = aunString(R.string.ad_open, "\u2066$domain\u2069")

/** The end of a domain says whose page it is, so a long one loses its front: "…dalw-water-trust.example". */
internal fun endThatFits(domain: String, fits: (String) -> Boolean): String {
    if (fits(domain)) return domain
    var cut = 1
    var most = domain.length - 1
    while (cut < most) {
        val middle = (cut + most) / 2
        if (fits(CUT + domain.drop(middle))) most = middle else cut = middle + 1
    }
    return CUT + domain.drop(cut)
}

@Composable
private fun Menu(modifier: Modifier, onAbout: () -> Unit, onReport: () -> Unit, onHide: () -> Unit) {
    var isOpen by remember { mutableStateOf(false) }

    val choose: (() -> Unit) -> (() -> Unit) = { action ->
        {
            isOpen = false
            action()
        }
    }
    Box(modifier) {
        IconButton(onClick = { isOpen = true }, modifier = Modifier.testTag("ad-menu")) {
            Icon(
                Icons.Filled.MoreVert,
                contentDescription = stringResource(R.string.ad_menu),
                tint = LocalFanous.current.colors.textSecondary.color
            )
        }
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            MenuEntry(R.string.ad_about, Icons.Outlined.Info, "ad-about", choose(onAbout))
            MenuEntry(R.string.ad_report, Icons.Outlined.Flag, "ad-report", choose(onReport))
            MenuEntry(R.string.ad_hide, Icons.Outlined.VisibilityOff, "ad-hide", choose(onHide))
        }
    }
}

@Composable
private fun MenuEntry(label: Int, icon: ImageVector, tag: String, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(stringResource(label)) },
    leadingIcon = { Icon(icon, contentDescription = null) },
    modifier = Modifier.testTag(tag),
    onClick = onClick
)

/** Calls [onSeen] when half of this was visible for one second without a break, with the app in front. */
@Composable
private fun Modifier.onceSeen(onSeen: () -> Unit): Modifier {
    var isHalfVisible by remember { mutableStateOf(false) }
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    // Without the focus something of ours or the system's is over the page: a sheet, a menu, the notifications
    val isInFront = state.isAtLeast(Lifecycle.State.RESUMED) && LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(isHalfVisible, isInFront) {
        if (isHalfVisible && isInFront) {
            delay(SEEN_MS)
            onSeen()
        }
    }
    return onGloballyPositioned {
        val seen = it.boundsInWindow()
        val whole = it.size.width.toFloat() * it.size.height
        isHalfVisible = whole > 0 && seen.width * seen.height >= whole * SEEN_SHARE
    }
}

private const val CARD_TAG = "ad-card"

/** With a word joiner: no line ends between the "…" and what it stands for. */
private const val CUT = "…\u2060"
private const val LINK_LINES = 2
private const val SEEN_MS = 1000L
private const val SEEN_SHARE = 0.5f
private const val LARGE_TEXT = 1.5f
private const val WIDE = 16f / 9f

/** The ⋮ button is over the card's corner: the words beside it leave it this much. */
private val MENU_ROOM = 38.dp
