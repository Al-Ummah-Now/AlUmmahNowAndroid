package net.alummahnow.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.design.components.fanousNavigationBarItemColors
import net.alummahnow.design.components.fanousNavigationRailItemColors
import net.alummahnow.design.components.fanousTabBarInk
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.feature.viewer.R as ViewerR

/** The places of the phone's bar and of the rail beside a wide window, in the rail's order. */
internal enum class BrowseTab(val label: Int, val icon: ImageVector) {
    HOME(R.string.browse_home, Icons.Filled.Home),
    SHORTS(ViewerR.string.collection_shorts, ShortsIcon),

    /** On a phone it is the first entry of More, and More is the current button there. */
    EXPLORE(R.string.browse_explore, Icons.Filled.Explore),
    SUBSCRIPTIONS(R.string.browse_subscriptions, Icons.Filled.Subscriptions),
    YOU(R.string.browse_nav_library, Icons.Filled.VideoLibrary)
}

/** The open More menu: whether Explore is in it (it has a place of its own in the rail), and which entry is the page behind. */
internal data class MoreMenu(val hasExplore: Boolean, val current: Int?)

/** The bar under a phone's page, or the rail beside a wide one, the same for guests and accounts. */
@Composable
internal fun BrowsingNavigation(
    current: BrowseTab?,
    onTab: (BrowseTab) -> Unit,
    onMore: (MoreMenu) -> Unit,
    /** The small window shows the page alone. */
    isBare: Boolean = false,
    content: @Composable (Modifier) -> Unit
) {
    // The page goes on as it is when the bar gives way to the rail, or to nothing
    val shown by rememberUpdatedState(content)
    val page = remember { movableContentOf<Modifier> { shown(it) } }
    // The web's phone tab bar colours (drawer bg/text/active text), so the selected label reads in every theme.
    val tabInk = fanousTabBarInk(LocalFanous.current)
    val barColors = fanousNavigationBarItemColors(tabInk)
    val railColors = fanousNavigationRailItemColors(tabInk)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp
        val items = BrowseTab.entries.filter { isWide || it != BrowseTab.EXPLORE }
            .map { tab -> BrowseItem(tab.label, tab.icon, tab == current) { onTab(tab) } } +
            BrowseItem(R.string.browse_more, Icons.Filled.MoreHoriz, !isWide && current == BrowseTab.EXPLORE) {
                onMore(MoreMenu(hasExplore = !isWide, current = R.string.browse_explore.takeIf { current == BrowseTab.EXPLORE }))
            }
        val hasLabels = labelsFit(items.map { stringResource(it.label) }, if (isWide) RAIL_LABEL else maxWidth / items.size - BAR_GAP)
        if (isBare) {
            page(Modifier.fillMaxSize())
        } else if (isWide) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(containerColor = tabInk.bar) {
                    items.forEach { item ->
                        NavigationRailItem(
                            selected = item.selected,
                            onClick = item.open,
                            icon = { BrowseIcon(item, hasLabels) },
                            label = if (hasLabels) ({ BrowseLabel(item) }) else null,
                            colors = railColors
                        )
                    }
                }
                val railInsets = NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)
                page(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(railInsets))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                val barInsets = NavigationBarDefaults.windowInsets.only(WindowInsetsSides.Bottom)
                page(Modifier.weight(1f).consumeWindowInsets(barInsets))
                // The web tab bar's top rule: `box-shadow: 0 -1px 0` primary at 30%.
                Box(Modifier.fillMaxWidth().height(1.dp).background(tabInk.rule))
                NavigationBar(containerColor = tabInk.bar, tonalElevation = 0.dp) {
                    items.forEach { item ->
                        NavigationBarItem(
                            selected = item.selected,
                            onClick = item.open,
                            icon = { BrowseIcon(item, hasLabels) },
                            label = if (hasLabels) ({ BrowseLabel(item) }) else null,
                            colors = barColors
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseIcon(item: BrowseItem, hasLabel: Boolean) = Icon(item.icon, if (hasLabel) null else stringResource(item.label))

@Composable
private fun BrowseLabel(item: BrowseItem) = Text(
    stringResource(item.label),
    maxLines = 2,
    textAlign = TextAlign.Center,
    style = browseLabelStyle(),
    fontWeight = if (item.selected) FontWeight.SemiBold else null
)

@Composable
private fun browseLabelStyle() =
    MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 0.sp)

/** With large text a label takes two lines. One that would be cut in a word leaves every icon alone, with its spoken name. */
@Composable
private fun labelsFit(labels: List<String>, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val style = browseLabelStyle().copy(fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    return remember(labels, width, style, density) {
        val (room, height) = with(density) { width.roundToPx() to LABEL_HEIGHT.roundToPx() }
        labels.all { label ->
            val whole = measurer.measure(label, style, constraints = Constraints(maxWidth = room.coerceAtLeast(0)))
            whole.lineCount <= 2 &&
                whole.size.height <= height &&
                label.split(' ').all { measurer.measure(it, style, softWrap = false).size.width <= room }
        }
    }
}

/** The way to Explore from Home and from Search, which on a phone is otherwise inside More. */
@Composable
internal fun ExploreLink(onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).testTag("explore-link")
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Filled.Explore, null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.browse_explore),
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleMedium
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A page that belongs to an account, for a guest. */
@Composable
internal fun SignInPage(title: String, body: String, isAvailable: Boolean, isSigningIn: Boolean, onSignIn: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).testTag("sign-in-page"),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (isAvailable) {
            Button(onSignIn, enabled = !isSigningIn) {
                Text(stringResource(if (isSigningIn) R.string.account_signing_in else R.string.account_sign_in))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowsingMore(actions: List<Pair<Int, () -> Unit>>, current: Int?, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            actions.forEach { (label, action) ->
                Surface(
                    onClick = {
                        onDismiss()
                        action()
                    },
                    modifier = Modifier.fillMaxWidth().semantics { selected = label == current }
                ) { MoreEntry(stringResource(label), label == current) }
            }
        }
    }
}

@Composable
private fun MoreEntry(label: String, isCurrent: Boolean) {
    val colors = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(label, fontWeight = if (isCurrent) FontWeight.SemiBold else null) },
        colors = if (isCurrent) {
            ListItemDefaults.colors(containerColor = colors.secondaryContainer, headlineColor = colors.onSecondaryContainer)
        } else {
            ListItemDefaults.colors()
        }
    )
}

private data class BrowseItem(val label: Int, val icon: ImageVector, val selected: Boolean, val open: () -> Unit)

private val BAR_GAP = 8.dp
private val RAIL_LABEL = 76.dp
private val LABEL_HEIGHT = 32.dp

/** A tall screen with a play sign cut out of it. */
private val ShortsIcon: ImageVector = ImageVector.Builder("Shorts", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
        moveTo(8f, 2f)
        horizontalLineTo(16f)
        arcTo(2f, 2f, 0f, false, true, 18f, 4f)
        verticalLineTo(20f)
        arcTo(2f, 2f, 0f, false, true, 16f, 22f)
        horizontalLineTo(8f)
        arcTo(2f, 2f, 0f, false, true, 6f, 20f)
        verticalLineTo(4f)
        arcTo(2f, 2f, 0f, false, true, 8f, 2f)
        close()
        moveTo(10f, 8.5f)
        lineTo(15f, 12f)
        lineTo(10f, 15.5f)
        close()
    }
}.build()
