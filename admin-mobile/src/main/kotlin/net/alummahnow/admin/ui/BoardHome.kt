package net.alummahnow.admin.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.BoardServices
import net.alummahnow.admin.board.BoardShell
import net.alummahnow.admin.board.BoardState
import net.alummahnow.admin.board.BoardWays
import net.alummahnow.admin.push.PushState
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.design.format.currentLocale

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
    val turnAlerts: suspend (Boolean) -> Unit,
    val onWide: (Boolean) -> Unit
)

/** The whole app for the signed-in member of staff; [review] is the page of a video in review. */
@Composable
internal fun BoardHome(
    model: BoardViewModel,
    profile: StaffProfile,
    host: BoardHost,
    onState: (BoardState) -> Unit,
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
            open = host.openInBrowser,
            deviceSettings = host.openSettings,
            turnAlerts = host.turnAlerts
        ),
        host.push,
        snackbar = host.snackbar,
        onWide = host.onWide
    )
}
