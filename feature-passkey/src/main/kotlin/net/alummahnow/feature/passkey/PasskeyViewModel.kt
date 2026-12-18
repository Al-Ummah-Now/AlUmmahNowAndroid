package net.alummahnow.feature.passkey

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.auth.passkey.PasskeyAuthenticator
import net.alummahnow.core.bridge.auth.passkey.PasskeyError
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.telemetry.NullTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.core.bridge.telemetry.TelemetryService

/** What went wrong, as the dialog shows it. [offerOtherWay] adds "Sign in another way" (sign-in problems). */
enum class PasskeyProblem(@param:StringRes val title: Int, @param:StringRes val body: Int, val offerOtherWay: Boolean) {
    NO_PASSKEY(R.string.passkey_none_title, R.string.passkey_none, true),
    SIGN_IN_FAILED(R.string.passkey_signin_problem_title, R.string.passkey_signin_failed, true),
    SIGN_IN_UNSUPPORTED(R.string.passkey_signin_problem_title, R.string.passkey_signin_unsupported, true),
    SIGN_IN_RATE_LIMITED(R.string.passkey_signin_problem_title, R.string.passkey_rate_limited, true),
    SIGN_IN_OFFLINE(R.string.passkey_signin_problem_title, R.string.passkey_offline, true),
    ADD_FAILED(R.string.passkey_add, R.string.passkey_add_failed, false),
    ADD_UNSUPPORTED(R.string.passkey_add, R.string.passkey_add_unsupported, false),
    ALREADY_ADDED(R.string.passkey_add, R.string.passkey_exists, false),
    LIMIT(R.string.passkey_add, R.string.passkey_limit, false),
    ADD_RATE_LIMITED(R.string.passkey_add, R.string.passkey_rate_limited, false),
    ADD_OFFLINE(R.string.passkey_add, R.string.passkey_offline, false),
    OTHER_ACCOUNT(R.string.passkey_add, R.string.passkey_other_account, false)
}

sealed interface PasskeyUiState {
    data object Idle : PasskeyUiState

    /** The OS sheet is up or the server is checking. */
    data class Working(val adding: Boolean) : PasskeyUiState

    data class Problem(val problem: PasskeyProblem, val diagnostic: PasskeyDiagnostic) : PasskeyUiState

    /** Adding needs a sign-in under 15 minutes old: "Sign in again", then the add runs again by itself. */
    data object StartStepUp : PasskeyUiState

    data class NeedsSignInAgain(val diagnostic: PasskeyDiagnostic) : PasskeyUiState

    /** The browser re-sign-in is open; [userId] must come back. */
    data class AwaitingSignIn(val userId: String?) : PasskeyUiState

    /** Signed in again as the same person: the screen retries the add with its authenticator. */
    data object RetryAdd : PasskeyUiState

    data object Added : PasskeyUiState
}

/**
 * Native passkey sign-in and "Add a passkey" for Studio and Admin. Cancel in the OS sheet is silent on screen (still
 * logged and reported like every other outcome); everything else is an in-app dialog with a Details line. The
 * authenticator is passed per call (it holds the Activity), never kept.
 */
class PasskeyViewModel(
    private val session: AccountSession,
    private val telemetry: TelemetryService = NullTelemetryService
) : ViewModel() {
    private val mutableState = MutableStateFlow<PasskeyUiState>(PasskeyUiState.Idle)
    val state: StateFlow<PasskeyUiState> = mutableState.asStateFlow()
    private val mutableAddHidden = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Accounts the server said "Add a passkey" is not there for (404 `feature_off`, e.g. no email provider for a staff
     * member's first passkey). The app drops the entry for them; nothing is said.
     */
    val addHidden: StateFlow<Set<String>> = mutableAddHidden.asStateFlow()

    fun signIn(authenticator: PasskeyAuthenticator, onSignedIn: (StudioAccount) -> Unit = {}) {
        if (mutableState.value is PasskeyUiState.Working) return
        mutableState.value = PasskeyUiState.Working(adding = false)
        viewModelScope.launch {
            mutableState.value = try {
                val account = session.signInWithPasskey(authenticator)
                AunLog.i("passkey", "signed in")
                onSignedIn(account)
                PasskeyUiState.Idle
            } catch (e: PasskeyError) {
                withDiagnostic("sign-in", e, signInProblem(e))
            } catch (e: CoreError) {
                val problem = if (e is CoreError.Network) PasskeyProblem.SIGN_IN_OFFLINE else PasskeyProblem.SIGN_IN_FAILED
                withDiagnostic("sign-in", e, problem)
            }
        }
    }

    fun add(authenticator: PasskeyAuthenticator) {
        if (mutableState.value is PasskeyUiState.Working) return
        val retry = mutableState.value == PasskeyUiState.RetryAdd
        mutableState.value = PasskeyUiState.Working(adding = true)
        viewModelScope.launch {
            mutableState.value = try {
                session.addPasskey(authenticator)
                PasskeyUiState.Added
            } catch (e: PasskeyError) {
                if (e is PasskeyError.Rejected && e.code == FEATURE_OFF) {
                    session.active.value?.userId?.let { id -> mutableAddHidden.value += id }
                    PasskeyUiState.Idle
                } else {
                    val problem = addProblem(e)
                    when {
                        e is PasskeyError.Cancelled -> PasskeyUiState.Idle
                        problem != null -> withDiagnostic("add", e, problem)
                        // Never launch a second browser flow automatically if the new sign-in is still stale.
                        retry -> PasskeyUiState.NeedsSignInAgain(PasskeyDiagnostic.from(e))
                        else -> PasskeyUiState.StartStepUp
                    }
                }
            } catch (e: CoreError) {
                val problem = if (e is CoreError.Network) PasskeyProblem.ADD_OFFLINE else PasskeyProblem.ADD_FAILED
                withDiagnostic("add", e, problem)
            }
        }
    }

    /** "Sign in again" was tapped; the app opens its browser step-up next. */
    fun signInAgainStarted() {
        mutableState.value = PasskeyUiState.AwaitingSignIn(session.active.value?.userId)
    }

    /** A sign-in finished. If it was the re-sign-in for an add, retry as long as it is the same person. */
    fun signedIn(account: StudioAccount?) {
        val waiting = mutableState.value as? PasskeyUiState.AwaitingSignIn ?: return
        mutableState.value = when {
            account == null -> stepUpProblem(PasskeyProblem.ADD_FAILED, "SignInAgainFailed")
            waiting.userId != null && account.userId != waiting.userId -> stepUpProblem(PasskeyProblem.OTHER_ACCOUNT, "DifferentAccount")
            else -> PasskeyUiState.RetryAdd
        }
    }

    fun dismiss() {
        mutableState.value = PasskeyUiState.Idle
    }

    private fun signInProblem(e: PasskeyError): PasskeyProblem? = when (e) {
        is PasskeyError.Cancelled -> null
        is PasskeyError.NoCredential -> PasskeyProblem.NO_PASSKEY
        is PasskeyError.Unsupported -> PasskeyProblem.SIGN_IN_UNSUPPORTED
        is PasskeyError.RateLimited -> PasskeyProblem.SIGN_IN_RATE_LIMITED
        else -> PasskeyProblem.SIGN_IN_FAILED
    }

    private fun addProblem(e: PasskeyError): PasskeyProblem? = when {
        e is PasskeyError.Cancelled -> null
        e is PasskeyError.StepUpRequired -> null
        e is PasskeyError.AlreadyRegistered -> PasskeyProblem.ALREADY_ADDED
        e is PasskeyError.Rejected && e.code == "exists" -> PasskeyProblem.ALREADY_ADDED
        e is PasskeyError.Rejected && e.code == "limit" -> PasskeyProblem.LIMIT
        e is PasskeyError.Rejected && e.code in STALE -> null
        e is PasskeyError.Unsupported || e is PasskeyError.NoCredential -> PasskeyProblem.ADD_UNSUPPORTED
        e is PasskeyError.RateLimited -> PasskeyProblem.ADD_RATE_LIMITED
        else -> PasskeyProblem.ADD_FAILED
    }

    private fun withDiagnostic(operation: String, error: Exception, problem: PasskeyProblem?): PasskeyUiState {
        val diagnostic = PasskeyDiagnostic.from(error)
        if (error is PasskeyError.Cancelled) return PasskeyUiState.Idle
        report(operation, diagnostic)
        return PasskeyUiState.Problem(requireNotNull(problem), diagnostic)
    }

    private fun stepUpProblem(problem: PasskeyProblem, reason: String): PasskeyUiState.Problem {
        val diagnostic = PasskeyDiagnostic(reason)
        report("add", diagnostic)
        return PasskeyUiState.Problem(problem, diagnostic)
    }

    private fun report(operation: String, diagnostic: PasskeyDiagnostic) {
        val details = diagnostic.text()
        AunLog.w("passkey", "$operation failed", "details" to details)
        if (telemetry.consent == TelemetryConsent.FULL) {
            telemetry.reportError("passkey.$operation.${diagnostic.type}", details)
            viewModelScope.launch { telemetry.flush() }
        }
    }

    private companion object {
        /** The web route's word for an old sign-in; treated like `step_up_required`. */
        val STALE = setOf("stale_sign_in")

        /** Auth's answer when the feature is off for this person (404); the entry point is hidden, no text. */
        const val FEATURE_OFF = "feature_off"
    }
}
