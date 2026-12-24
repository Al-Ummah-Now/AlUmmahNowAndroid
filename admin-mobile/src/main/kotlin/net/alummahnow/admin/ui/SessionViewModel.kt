package net.alummahnow.admin.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.admin.AdminServices
import net.alummahnow.admin.R
import net.alummahnow.admin.push.PushState
import net.alummahnow.admin.security.StepUp
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.ReviewError
import net.alummahnow.core.bridge.admin.StaffProfile
import net.alummahnow.core.bridge.studio.SignInMode

sealed interface SignInState {
    data object Idle : SignInState
    data object InBrowser : SignInState
    data object Completing : SignInState
    data class Error(@param:StringRes val message: Int) : SignInState
}

sealed interface ProfileState {
    data object Loading : ProfileState
    data class Ready(val profile: StaffProfile) : ProfileState
    data object NotStaff : ProfileState

    /** Staff, but the site takes nothing from this account until it has signed in with a passkey. */
    data object PasskeyRequired : ProfileState
    data object Offline : ProfileState
    data object Failed : ProfileState
}

/** Sign-in, the staff check, step-up and sign-out (AUN-ADMIN-NATIVE, Auth). */
class SessionViewModel(private val services: AdminServices) : ViewModel() {
    private val mutableSignIn = MutableStateFlow<SignInState>(SignInState.Idle)
    val signIn: StateFlow<SignInState> = mutableSignIn.asStateFlow()
    private val mutableProfile = MutableStateFlow<ProfileState>(ProfileState.Loading)
    val profile: StateFlow<ProfileState> = mutableProfile.asStateFlow()

    /** A one-off message for the snackbar (string resource). */
    val notice = MutableStateFlow<Int?>(null)
    val push = MutableStateFlow<PushState?>(null)

    /** The action waiting for a fresh sign-in, and who must sign in. */
    private var pendingStepUp: (() -> Unit)? = null
    private var stepUpUser: String? = null

    /** Someone waits for the answer of [signInAgain]. */
    private var waiting: CompletableDeferred<Boolean>? = null

    /** Whose account needed a passkey. */
    private var passkeyUser: String? = null

    fun beginSignIn(): String? = try {
        services.session.beginSignIn(SignInMode.DEFAULT).also { mutableSignIn.value = SignInState.InBrowser }
    } catch (e: CoreError) {
        AunLog.e("auth", "sign-in could not start", e)
        mutableSignIn.value = SignInState.Error(R.string.signin_failed)
        null
    }

    /**
     * Runs [action] now when the last sign-in is under 15 minutes old; otherwise returns the step-up URL
     * (`prompt=login&max_age=900`) to open, and runs [action] after the redirect comes back as the same person.
     */
    fun requireStepUp(force: Boolean = false, action: () -> Unit): String? {
        if (!force && services.stepUp.isFresh) {
            action()
            return null
        }
        return try {
            services.session.beginStepUp(StepUp.MAX_AGE_SECONDS).also {
                pendingStepUp = action
                stepUpUser = services.session.active.value?.userId
                mutableSignIn.value = SignInState.InBrowser
            }
        } catch (e: CoreError) {
            AunLog.e("auth", "step-up could not start", e)
            notice.value = R.string.stepup_failed
            null
        }
    }

    /** A fresh sign-in of the same person, for a request that waits for it; false when it did not come. */
    suspend fun signInAgain(open: (String) -> Unit): Boolean {
        waiting?.complete(false)
        val answer = CompletableDeferred<Boolean>()
        waiting = answer
        val url = requireStepUp(force = true) { answer.complete(true) }
        if (url == null) answer.complete(false) else open(url)
        return try {
            answer.await()
        } finally {
            if (waiting === answer) waiting = null
        }
    }

    fun complete(redirectUrl: String) {
        mutableSignIn.value = SignInState.Completing
        viewModelScope.launch {
            runCatching { services.session.completeSignIn(redirectUrl) }.fold(
                onSuccess = { account ->
                    mutableSignIn.value = SignInState.Idle
                    val action = pendingStepUp
                    val expected = stepUpUser
                    pendingStepUp = null
                    stepUpUser = null
                    if (action != null && expected != null && account.userId != expected) {
                        waiting?.complete(false)
                        notice.value = R.string.stepup_other_account
                        return@fold
                    }
                    services.stepUp.signedIn()
                    if (action != null) action() else loadProfile()
                },
                onFailure = { e ->
                    AunLog.e("auth", "sign-in failed", e)
                    val wasStepUp = pendingStepUp != null
                    waiting?.complete(false)
                    pendingStepUp = null
                    stepUpUser = null
                    mutableSignIn.value = SignInState.Error(
                        when {
                            redirectUrl.contains("error=access_denied") -> R.string.signin_cancelled
                            e is CoreError.Network -> R.string.error_offline
                            else -> R.string.signin_failed
                        }
                    )
                    if (wasStepUp) notice.value = R.string.stepup_failed
                }
            )
        }
    }

    /**
     * Back from the browser. The pending step-up action is kept: on a device the redirect's intent arrives just before
     * this resume, so clearing it here would drop the action the person just signed in for. It is replaced by the next
     * step-up, checked against [stepUpUser], and cleared on sign-out.
     */
    fun browserClosed() {
        if (mutableSignIn.value == SignInState.InBrowser) mutableSignIn.value = SignInState.Idle
        val left = waiting ?: return
        viewModelScope.launch {
            delay(REDIRECT_MS)
            // No redirect came: the person closed the browser.
            if (mutableSignIn.value != SignInState.Completing) left.complete(false)
        }
    }

    /** A native passkey sign-in finished: it counts as a fresh sign-in for step-up. */
    fun passkeySignedIn() {
        services.stepUp.signedIn()
        mutableSignIn.value = SignInState.Idle
        val before = passkeyUser ?: return
        passkeyUser = null
        viewModelScope.launch {
            // Two staff sign-ins never stay side by side.
            if (services.session.active.value?.userId != before) {
                runCatching { services.session.signOut(before) }.onFailure { AunLog.e("auth", "sign-out failed", it) }
            }
            loadProfile()
        }
    }

    /** The site takes nothing from this account until it has signed in with a passkey. */
    fun passkeyIsNeeded() {
        passkeyUser = services.session.active.value?.userId ?: return
        mutableProfile.value = ProfileState.PasskeyRequired
    }

    /** The server no longer accepts the sign-in: back to the first page, which says so. */
    suspend fun signInEnded() {
        if (services.session.active.value == null) return
        signOut()
        mutableSignIn.value = SignInState.Error(R.string.board_sign_in_expired)
    }

    fun noBrowser() {
        waiting?.complete(false)
        mutableSignIn.value = SignInState.Error(R.string.signin_no_browser)
    }

    fun loadProfile() {
        mutableProfile.value = ProfileState.Loading
        viewModelScope.launch {
            passkeyUser = null
            mutableProfile.value = try {
                ProfileState.Ready(services.review.profile())
            } catch (_: ReviewError.PasskeyRequired) {
                passkeyUser = services.session.active.value?.userId
                ProfileState.PasskeyRequired
            } catch (_: ReviewError.NotStaff) {
                ProfileState.NotStaff
            } catch (_: ReviewError.Offline) {
                ProfileState.Offline
            } catch (e: CoreError) {
                AunLog.e("admin", "profile failed", e)
                if (e is CoreError.Network) ProfileState.Offline else ProfileState.Failed
            }
        }
    }

    /** Signs this account out here and at the auth server; returns the logout page to open (or null). */
    suspend fun signOut(): String? {
        val userId = services.session.active.value?.userId ?: return null
        return runCatching { services.session.signOut(userId) }
            .onFailure { AunLog.e("auth", "sign-out failed", it) }
            .getOrNull()
            .also {
                pendingStepUp = null
                stepUpUser = null
                waiting?.complete(false)
                passkeyUser = null
                services.stepUp.forget()
                services.lock.lockNow()
                mutableProfile.value = ProfileState.Loading
            }
    }

    private companion object {
        /** The redirect comes just before or after the app is on screen again. */
        const val REDIRECT_MS = 1_500L
    }
}
