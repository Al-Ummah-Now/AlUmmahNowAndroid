package net.alummahnow.admin.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.board.BoardShell
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.BoardWays
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.widgets.AdminWidgetKind
import net.alummahnow.admin.widgets.AdminWidgets
import net.alummahnow.admin.widgets.AdminWidgetsPage
import net.alummahnow.admin.widgets.WidgetsPage
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.design.format.currentLocale
import net.alummahnow.widgets.R as WidgetR

/** Keeps the pages and what they read while the activity is made anew, and only for the account that read it. */
class BoardViewModel(private val services: BoardServices, private val clock: () -> Instant) : ViewModel() {
    /** Told why something could not be read or done. */
    var onFailure: (AdminFailure) -> Unit = {}
    private var held: Held? = null

    private class Held(val profile: StaffProfile, val state: BoardState, val scope: CoroutineScope)

    /** Another account, or other rights for the same one, starts from nothing. */
    fun state(profile: StaffProfile, language: String): BoardState {
        held?.takeIf { it.profile == profile }?.let { return it.state }
        forget()
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext.job))
        val state = BoardState(services, profile, language, scope, { onFailure(it) }, clock)
        held = Held(profile, state, scope)
        return state
    }

    fun forget() {
        held?.scope?.cancel()
        held = null
    }
}

/** What the board needs from the app around it. */
internal class BoardHost(
    val snackbar: SnackbarHostState,
    val push: PushState?,
    val online: Boolean,
    val signInAgain: suspend () -> Boolean,
    val openInBrowser: (String) -> Unit,
    val openSettings: () -> Unit,
    /** The language picked in the app or for it in Android's settings; null while it matches the device. */
    val language: String?,
    val turnAlerts: suspend (Boolean) -> Unit,
    val onWide: (Boolean) -> Unit,
    val widgets: AdminWidgets?
)

/** The whole app for the signed-in member of staff; [review] is the page of a video in review and [reviews] a list of them. */
@Composable
internal fun BoardHome(
    model: BoardViewModel,
    profile: StaffProfile,
    host: BoardHost,
    onState: (BoardState) -> Unit,
    reviews: @Composable (BoardState, ReviewTab, Modifier) -> Unit,
    review: @Composable (BoardState, String, Modifier) -> Unit
) {
    val language = currentLocale().language
    val state = remember(model, profile) { model.state(profile, language) }
    SideEffect {
        onState(state)
        state.action.isOffline = { !host.online }
        state.action.signInAgain = host.signInAgain
    }
    LaunchedEffect(state, language) { state.launch { state.reload(language) } }
    BoardShell(
        state,
        BoardWays(
            review = { id, modifier -> review(state, id, modifier) },
            reviews = { tab, modifier -> reviews(state, tab, modifier) },
            open = host.openInBrowser,
            deviceSettings = host.openSettings,
            language = host.language,
            turnAlerts = host.turnAlerts,
            widgets = host.widgets?.let { { WidgetsRoute(it, host.snackbar) } }
        ),
        host.push,
        snackbar = host.snackbar,
        onWide = host.onWide
    )
}

/** The page of the home screen widgets, with what is placed and chosen on this device. */
@Composable
private fun WidgetsRoute(widgets: AdminWidgets, snackbar: SnackbarHostState) {
    val pace by widgets.settings.pace.collectAsStateWithLifecycle()
    var placed by remember { mutableStateOf(emptyMap<AdminWidgetKind, Int>()) }
    val scope = rememberCoroutineScope()
    val byHand = stringResource(WidgetR.string.widget_add_by_hand)
    // The launcher's own dialog is over this page while it adds one.
    LifecycleResumeEffect(widgets) {
        placed = widgets.widgets().groupingBy { it.kind }.eachCount()
        onPauseOrDispose { }
    }
    WidgetsPage(
        AdminWidgetsPage(
            pace,
            placed,
            sample = { kind, size -> widgets.sample(kind, size) },
            onAdd = if (widgets.canAdd) ({ kind -> if (!widgets.add(kind)) scope.launch { snackbar.showSnackbar(byHand) } }) else null,
            onPace = widgets::setPace,
            onRefresh = { scope.launch { widgets.refreshNow() } }
        )
    )
}
