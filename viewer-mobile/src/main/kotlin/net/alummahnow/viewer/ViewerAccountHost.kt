package net.alummahnow.viewer

import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.deletion.DeletionStage
import net.alummahnow.design.components.ConfirmDialog
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.isolate
import net.alummahnow.feature.account.R as AccountR
import net.alummahnow.feature.account.deletion.AccountDeletionViewModel
import net.alummahnow.feature.account.deletion.DeleteAccountDialog
import net.alummahnow.feature.account.deletion.DeleteAccountUiState
import net.alummahnow.feature.account.deletion.PURGE_DAYS
import net.alummahnow.feature.account.signin.SignInUiState
import net.alummahnow.feature.account.signin.SignInViewModel

/**
 * The viewer's account: browser sign-in (PKCE, Studio's [SignInViewModel]), the account sheet, sign-out and Studio's
 * account deletion. One account at a time: a sign-in as someone else replaces the previous account on this device.
 */
@Stable
internal class ViewerAccountController(
    private val container: ViewerContainer,
    private val session: AccountSession?,
    private val signInModel: SignInViewModel?,
    val deletion: AccountDeletionViewModel?,
    private val openSignIn: (String) -> Boolean,
    private val scope: CoroutineScope
) {
    val available: Boolean get() = session != null && signInModel != null
    var signInState: SignInUiState by mutableStateOf(SignInUiState.Idle)
    val signingIn: Boolean get() = signInState == SignInUiState.InBrowser || signInState == SignInUiState.Completing
    var sheetOpen by mutableStateOf(false)
    var confirmSignOut by mutableStateOf(false)

    /** Deletions started on this device and not finished. */
    val deletionRecords = container.deletionRecords?.records

    /** The deletion's sign-in or the logout page, in the same browser session as sign-in. */
    fun openForDeletion(url: String): Boolean = openSignIn(url)

    fun signIn() {
        val model = signInModel ?: return
        model.start(SignInMode.DEFAULT)?.let { url -> if (!openSignIn(url)) model.noBrowser() }
    }

    fun openSheet() {
        sheetOpen = true
    }

    /** A redirect came back: finish the sign-in, then tell the deletion (a sign-in it asked for only lets them confirm). */
    fun complete(url: String) {
        val model = signInModel ?: return
        val session = session ?: return
        model.complete(url, onError = { deletion?.signInFailed() }) {
            val active = session.active.value
            val deleting = deletion?.state?.value?.target != null
            deletion?.signInCompleted(url, active)
            // Not during a deletion: its own sign-in decides which account stays active.
            if (!deleting && active != null) {
                scope.launch {
                    session.accounts.value.filter { it.userId != active.userId }.forEach { other ->
                        runCatching { session.signOut(other.userId) }.onFailure { AunLog.w("auth", "previous account not revoked") }
                        container.forget(other.userId)
                    }
                }
            }
        }
    }

    fun signOut() {
        confirmSignOut = false
        sheetOpen = false
        scope.launch {
            runCatching { container.signOut() }
                .onSuccess { session?.logoutUrl?.let(openSignIn) }
                .onFailure { AunLog.e("auth", "sign-out failed", it) }
        }
    }

    fun deleteAccount() {
        sheetOpen = false
        val active = session?.active?.value ?: return
        // A viewer may own channels (from the site); their number is not known here, so the dialog says what happens.
        deletion?.open(active, ownedChannels = null)
    }

    fun signInAgain() {
        sheetOpen = false
        val model = signInModel ?: return
        model.start(SignInMode.DEFAULT)?.let { url -> if (!openSignIn(url)) model.noBrowser() }
    }
}

@Composable
internal fun rememberViewerAccount(
    container: ViewerContainer,
    redirects: Flow<String>,
    openSignIn: (String) -> Boolean
): ViewerAccountController {
    val session = container.session
    val deletionApi = container.deletion
    val signInModel: SignInViewModel? = session?.let { viewModel(key = "viewer-sign-in") { SignInViewModel(it) } }
    val deletionModel: AccountDeletionViewModel? = if (session != null && deletionApi != null) {
        viewModel(key = "viewer-deletion") { AccountDeletionViewModel(session, deletionApi, forgetClient = container::forget) }
    } else {
        null
    }
    val scope = rememberCoroutineScope()
    val controller = remember(container) {
        ViewerAccountController(container, session, signInModel, deletionModel, openSignIn, scope)
    }
    signInModel?.let { model ->
        val state by model.state.collectAsStateWithLifecycle()
        controller.signInState = state
    }
    LaunchedEffect(controller) { redirects.collect(controller::complete) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        signInModel?.browserClosed()
        deletionModel?.settle()
    }
    return controller
}

/** Sign-in errors, the account sheet, sign-out confirmation and the deletion dialog with its outcome. */
@Composable
internal fun ViewerAccountDialogs(
    account: ViewerAccountController,
    authState: AuthState,
    sheetIdentity: AuthState.SignedIn? = null,
    onEditProfile: (() -> Unit)? = null,
    onPrivacy: (() -> Unit)? = null,
    destinations: List<ViewerAccountDestination> = emptyList(),
    identities: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val error = account.signInState as? SignInUiState.Error
    val errorText = error?.let { stringResource(it.message) }
    LaunchedEffect(error) { errorText?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

    val signedIn = authState as? AuthState.SignedIn
    val deletion = account.deletion
    val deletionState = deletion?.state?.collectAsStateWithLifecycle()?.value ?: DeleteAccountUiState()
    val records = account.deletionRecords?.collectAsStateWithLifecycle()?.value.orEmpty()
    val deletionStarted = signedIn != null && records.any { it.userId == signedIn.accountId && it.stage != DeletionStage.DELETED }

    if (account.sheetOpen && signedIn != null) {
        ViewerAccountSheet(
            account = sheetIdentity ?: signedIn,
            deletionStarted = deletionStarted,
            identities = identities,
            onSignInAgain = account::signInAgain,
            onSignOut = {
                account.sheetOpen = false
                account.confirmSignOut = true
            },
            onDeleteAccount = account::deleteAccount,
            onDismiss = { account.sheetOpen = false },
            onEditProfile = onEditProfile?.let { open ->
                {
                    account.sheetOpen = false
                    open()
                }
            },
            destinations = destinations.map { destination ->
                destination.copy(onOpen = {
                    account.sheetOpen = false
                    destination.onOpen()
                })
            },
            onPrivacy = onPrivacy?.let { open ->
                {
                    account.sheetOpen = false
                    open()
                }
            }
        )
    }
    if (account.confirmSignOut && signedIn != null) {
        ConfirmDialog(
            title = aunString(R.string.account_sign_out_title, isolate(signedIn.displayName)),
            message = stringResource(R.string.account_sign_out_body),
            confirmLabel = stringResource(R.string.account_sign_out),
            onConfirm = account::signOut,
            onDismiss = { account.confirmSignOut = false }
        )
    }
    if (deletion != null && deletionState.target != null) {
        DeleteAccountDialog(deletionState, onConfirm = { deletion.confirm(account::openForDeletion) }, onClose = deletion::close)
    }
    val notice = deletionState.notice
    if (deletion != null && notice != null) {
        val text = stringResource(notice.text)
        AlertDialog(
            onDismissRequest = deletion::noticeShown,
            modifier = Modifier.testTag("deletion-notice"),
            text = { Text(if (notice.withPurge) text + " " + aunString(AccountR.string.studio_delete_done_purge, PURGE_DAYS) else text) },
            confirmButton = { TextButton(onClick = deletion::noticeShown) { Text(stringResource(R.string.account_notice_ok)) } }
        )
    }
}
