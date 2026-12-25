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
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import net.alummahnow.admin.R
import net.alummahnow.admin.ui.ConfirmSheet
import net.alummahnow.core.bridge.admin.AdminCheck
import net.alummahnow.core.bridge.admin.AdminDecision
import net.alummahnow.design.components.fanousNavigationBarItemColors
import net.alummahnow.design.components.fanousNavigationRailItemColors
import net.alummahnow.design.components.fanousTabBarInk
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.badgeCap9Label
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.LocalFanous

/** The whole Admin app: five sections in a bar on a phone and a rail on a wide window, pages over them, settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardShell(state: BoardState, onDeviceSettings: () -> Unit, modifier: Modifier = Modifier) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    var change by remember { mutableStateOf<AdminCheck?>(null) }
    var act by remember { mutableStateOf<Pair<String, BoardAct>?>(null) }

    fun say(text: Int, name: String) {
        scope.launch { snackbar.showSnackbar(resources.aunString(text, name)) }
    }

    fun done(id: String, text: Int, title: String) {
        state.finish(id)
        say(text, title)
    }

    fun answer(item: AdminDecision, answer: Answer) {
        state.answer(item)
        scope.launch {
            val told = snackbar.showSnackbar(resources.aunString(answer.done, item.title), resources.getString(R.string.undo))
            if (told == SnackbarResult.ActionPerformed) state.undo(item)
        }
    }

    BackHandler(enabled = state.pages.isNotEmpty()) { state.back() }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= WIDE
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
                Box(Modifier.padding(padding)) {
                    Page(state, wide, onDeviceSettings, ::done, ::answer, { change = it }, { name, what -> act = name to what })
                }
            }
        }
    }
    change?.let { wanted ->
        ConfirmSheet(
            title = aunString(R.string.board_checks_change, stringResource(wanted.kind.label), stringResource(wanted.state.label)),
            body = stringResource(wanted.kind.effect(wanted.state)),
            confirmLabel = stringResource(R.string.board_checks_apply),
            onConfirm = {
                state.set(wanted.kind, wanted.state)
                change = null
                say(R.string.board_checks_saved, "")
            },
            onDismiss = { change = null }
        )
    }
    act?.let { (name, what) ->
        ConfirmSheet(
            title = stringResource(what.label),
            body = stringResource(what.about),
            confirmLabel = stringResource(what.label),
            onConfirm = {
                act = null
                say(what.done, name)
            },
            onDismiss = { act = null }
        )
    }
}

@Composable
private fun title(state: BoardState): String = when (state.pages.lastOrNull()) {
    null -> stringResource(state.section.label)
    is BoardPage.Decision -> stringResource(R.string.board_section_decisions)
    is BoardPage.Person -> stringResource(R.string.board_people_title)
    is BoardPage.Channel -> stringResource(R.string.board_channels_title)
    is BoardPage.Cause -> stringResource(R.string.board_causes_title)
    is BoardPage.Job -> stringResource(R.string.board_jobs_title)
    BoardPage.Live -> stringResource(R.string.board_live_title)
    BoardPage.Site -> stringResource(R.string.board_site_title)
    BoardPage.Settings -> stringResource(R.string.settings)
    BoardPage.Checks -> stringResource(R.string.board_checks_title)
    BoardPage.Alerts -> stringResource(R.string.board_alerts_title)
}

@Composable
private fun Page(
    state: BoardState,
    wide: Boolean,
    onDeviceSettings: () -> Unit,
    onDone: (String, Int, String) -> Unit,
    onAnswer: (AdminDecision, Answer) -> Unit,
    onCheck: (AdminCheck) -> Unit,
    onAct: (String, BoardAct) -> Unit
) {
    when (val page = state.pages.lastOrNull()) {
        null -> when (state.section) {
            BoardSection.OVERVIEW -> OverviewPage(state)
            BoardSection.DECISIONS -> DecisionsPage(state, wide, onAnswer)
            BoardSection.ERRORS -> ErrorsPage(state, onDone)
            BoardSection.PEOPLE -> PeoplePage(state)
            BoardSection.FIGURES -> FiguresPage(state)
        }
        is BoardPage.Decision -> state.open.firstOrNull { it.id == page.id }?.let { DecisionPage(state, it, onAnswer) }
        is BoardPage.Person -> state.board.people.firstOrNull { it.id == page.id }?.let { person ->
            PersonPage(state, person) { onAct(person.name, it) }
        }
        is BoardPage.Channel -> state.board.channels.firstOrNull { it.id == page.id }?.let { channel ->
            ChannelPage(state, channel) { onAct(channel.name, it) }
        }
        is BoardPage.Cause -> state.causes.firstOrNull { it.id == page.id }?.let { CausePage(state, it, onDone) }
        is BoardPage.Job -> state.jobs.firstOrNull { it.id == page.id }?.let { JobPage(state, it, onDone) }
        BoardPage.Live -> LivePage(state)
        BoardPage.Site -> SitePage(state)
        BoardPage.Settings -> SettingsPage(state, onDeviceSettings)
        BoardPage.Checks -> ChecksPage(state, onCheck)
        BoardPage.Alerts -> AlertsPage()
    }
}

@Composable
private fun SectionIcon(state: BoardState, section: BoardSection) {
    val count = when (section) {
        BoardSection.DECISIONS -> state.open.size
        BoardSection.ERRORS -> if (state.access.seesErrors) state.causes.size else 0
        else -> 0
    }
    BadgedBox(badge = { badgeCap9Label(count)?.let { CountBadge(it) } }) { Icon(section.icon, contentDescription = null) }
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
