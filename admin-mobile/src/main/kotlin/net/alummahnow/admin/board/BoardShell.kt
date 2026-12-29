package net.alummahnow.admin.board

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.admin.R
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.ui.Labels
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.design.components.fanousNavigationBarItemColors
import net.alummahnow.design.components.fanousNavigationRailItemColors
import net.alummahnow.design.components.fanousTabBarInk
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.theme.LocalFanous

/**
 * The ways out of the board: the review page of a video, a list of reviews, a page in the browser, the device's own settings
 * and its alerts.
 */
class BoardWays(
    val review: @Composable (String, Modifier) -> Unit,
    val reviews: @Composable (ReviewTab, Modifier) -> Unit,
    val open: (String) -> Unit,
    val deviceSettings: () -> Unit,
    val turnAlerts: suspend (Boolean) -> Unit,
    /** The page of the home screen widgets; null in a build without them. */
    val widgets: (@Composable () -> Unit)? = null,
    /** The language picked for the app; null while it matches the device. */
    val language: String? = null
)

/** The whole Admin app: five sections in a bar on a phone and a rail on a wide window, pages over them, settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardShell(
    state: BoardState,
    ways: BoardWays,
    push: PushState?,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onWide: (Boolean) -> Unit = {}
) {
    val resources = LocalResources.current
    LaunchedEffect(state, resources) { state.messages.collect { text -> snackbar.showSnackbar(text(resources)) } }
    BackHandler(enabled = state.canGoBack) { state.back() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
        LaunchedEffect(wide) { onWide(wide) }
        Row {
            if (wide) SectionRail(state)
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(title(state), maxLines = 1) },
                        navigationIcon = {
                            if (state.pages.isNotEmpty()) {
                                IconButton(onClick = state::back, modifier = Modifier.testTag("back")) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                                }
                            }
                        },
                        actions = {
                            if (state.pages.isEmpty()) {
                                IconButton(onClick = { state.show(BoardPage.Settings) }, modifier = Modifier.testTag("settings")) {
                                    Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                                }
                            }
                        }
                    )
                },
                bottomBar = { if (!wide) SectionBar(state) },
                snackbarHost = { SnackbarHost(snackbar) }
            ) { padding ->
                Box(Modifier.padding(padding)) { Page(state, wide, ways, push) }
            }
        }
    }
}

@Composable
private fun title(state: BoardState): String = when (val page = state.pages.lastOrNull()) {
    null -> stringResource(state.section.label)
    is BoardPage.Decision -> stringResource(R.string.board_section_decisions)
    is BoardPage.Reviews -> stringResource(Labels.reviewTab(page.tab))
    is BoardPage.Person -> stringResource(R.string.board_people_title)
    is BoardPage.Channel -> stringResource(R.string.board_channels_title)
    is BoardPage.Cause -> stringResource(R.string.board_causes_title)
    is BoardPage.Job -> stringResource(R.string.board_jobs_title)
    BoardPage.Live -> stringResource(R.string.board_live_title)
    BoardPage.Site -> stringResource(R.string.board_site_title)
    BoardPage.Settings -> stringResource(R.string.settings)
    BoardPage.Checks -> stringResource(R.string.board_checks_title)
    BoardPage.Alerts -> stringResource(R.string.board_alerts_title)
    BoardPage.Widgets -> stringResource(R.string.admin_widgets_title)
}

@Composable
private fun Page(state: BoardState, wide: Boolean, ways: BoardWays, push: PushState?) {
    when (val page = state.pages.lastOrNull()) {
        null -> when (state.section) {
            BoardSection.OVERVIEW -> OverviewPage(state)
            BoardSection.DECISIONS -> DecisionsPage(state, wide, ways)
            BoardSection.ERRORS -> ErrorsPage(state)
            BoardSection.PEOPLE -> PeoplePage(state)
            BoardSection.FIGURES -> FiguresPage(state)
        }
        is BoardPage.Decision -> DecisionPage(state, page.id, ways)
        is BoardPage.Reviews -> key(page.tab) { ways.reviews(page.tab, Modifier.fillMaxSize().testTag("page-reviews")) }
        is BoardPage.Person -> PersonPage(state, page.id)
        is BoardPage.Channel -> ChannelPage(state, page.id)
        is BoardPage.Cause -> CausePage(state, page.id)
        is BoardPage.Job -> JobPage(state, page.id)
        BoardPage.Live -> LivePage(state)
        BoardPage.Site -> SitePage(state)
        BoardPage.Settings -> SettingsPage(state, hasWidgets = ways.widgets != null, ways.language, ways.deviceSettings)
        BoardPage.Checks -> ChecksPage(state)
        BoardPage.Alerts -> AlertsPage(state, push, ways.turnAlerts)
        BoardPage.Widgets -> ways.widgets?.invoke()
    }
}

@Composable
private fun SectionIcon(state: BoardState, section: BoardSection) {
    BadgedBox(badge = { badgeLabel(state.badge(section))?.let { CountBadge(it) } }) { Icon(section.icon, contentDescription = null) }
}

/** The number itself up to 99, as on iPhone; null for none. */
@Composable
private fun badgeLabel(count: Int): String? = when {
    count <= 0 -> null
    count > MOST -> numberLabel(MOST.toLong()) + "+"
    else -> numberLabel(count.toLong())
}

/**
 * A count at the outer corner of its icon. The icons are not mirrored, so in Arabic it would lie on what tells them apart
 * (the head of the wrench): it sits further out there. Arabic digits are small in their font and tall in their line; the
 * pill is the same in both languages.
 */
@Composable
private fun CountBadge(label: String) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val height = with(LocalDensity.current) { 16.sp.toDp() }
    Badge(Modifier.offset(x = if (isRtl) 7.dp else 0.dp).height(height)) {
        Text(
            label,
            Modifier.wrapContentHeight(unbounded = true),
            fontSize = if (AunFormat.isArabic(currentLocale())) 13.sp else TextUnit.Unspecified
        )
    }
}

@Composable
private fun SectionBar(state: BoardState) {
    NavigationBar(containerColor = fanousTabBarInk(LocalFanous.current).bar) {
        state.access.sections.forEach { section ->
            NavigationBarItem(
                selected = state.section == section,
                onClick = { state.go(section) },
                icon = { SectionIcon(state, section) },
                label = { Text(stringResource(section.label), maxLines = 1) },
                colors = fanousNavigationBarItemColors(),
                modifier = Modifier.testTag("section-${section.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun SectionRail(state: BoardState) {
    NavigationRail(containerColor = fanousTabBarInk(LocalFanous.current).bar) {
        state.access.sections.forEach { section ->
            NavigationRailItem(
                selected = state.section == section,
                onClick = { state.go(section) },
                icon = { SectionIcon(state, section) },
                label = { Text(stringResource(section.label), maxLines = 1) },
                colors = fanousNavigationRailItemColors(),
                modifier = Modifier.testTag("section-${section.name.lowercase()}")
            )
        }
    }
}

private val WIDE = 840.dp
private const val MOST = 99
