package net.alummahnow.feature.studio.channels

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.AccountStanding
import net.alummahnow.core.bridge.studio.ChannelRefusal
import net.alummahnow.core.bridge.studio.CreatorAccess
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioError
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.attempt
import net.alummahnow.feature.studio.studioMessage

/** What an account without a channel sees. */
sealed interface FirstChannelUiState {
    data object Loading : FirstChannelUiState

    /** Whether a channel may be created could not be read. */
    data class Failed(@param:StringRes val message: Int) : FirstChannelUiState
    data class Page(val step: FirstChannelStep, val refresh: FirstChannelRefresh = FirstChannelRefresh.Idle) : FirstChannelUiState
}

sealed interface FirstChannelStep {
    /** The server lets this account create a channel. */
    data class Form(
        val name: String = "",
        val creating: Boolean = false,
        val error: FirstChannelError? = null,
        /** The Terms come first; the channel is created once they are accepted. */
        val askingTerms: Boolean = false,
        val canUpload: Boolean = true
    ) : FirstChannelStep {
        val canCreate: Boolean get() = name.isNotBlank() && !creating
    }

    /** It doesn't. [upgrade] is the website's page to go on with, null when that page is off. */
    data class NotAllowed(val upgrade: UpgradeMode?, val another: Boolean = false) : FirstChannelStep
    data object Suspended : FirstChannelStep
    data object PendingDeletion : FirstChannelStep
}

/** Why the channel was not created, and what helps. */
data class FirstChannelError(@param:StringRes val message: Int, val fix: Fix = Fix.RETRY) {
    enum class Fix { RETRY, NAME, PROFILE, TERMS }
}

sealed interface FirstChannelRefresh {
    data object Idle : FirstChannelRefresh
    data object Working : FirstChannelRefresh
    data object NothingNew : FirstChannelRefresh
    data class Failed(@param:StringRes val message: Int) : FirstChannelRefresh
}

/**
 * The first channel of [userId]. The server decides who may create one; [repository] acts as that account only, and an
 * answer that comes after a sign-out or an account change is dropped.
 */
class FirstChannelViewModel(
    private val session: AccountSession,
    private val repository: StudioRepository,
    private val userId: String,
    /** The account has channels now; the second value is the one to open, null to let the person choose. */
    private val onChannels: (List<StudioChannel>, String?) -> Unit,
    /** The server refused the channel because the Terms are not accepted: they must be read again. */
    private val onTermsRefused: () -> Unit
) : ViewModel() {
    private val mutableState = MutableStateFlow<FirstChannelUiState>(FirstChannelUiState.Loading)
    val state: StateFlow<FirstChannelUiState> = mutableState.asStateFlow()
    private var access: CreatorAccess? = null
    private var name = ""
    private var readJob: Job? = null

    private val page get() = mutableState.value as? FirstChannelUiState.Page
    private val form get() = page?.step as? FirstChannelStep.Form
    private val isActive get() = session.active.value?.userId == userId

    /** The page is in front, for the first time or again (from the browser, where access may have been given). */
    fun resumed() {
        if (page == null) load() else read(quiet = true)
    }

    fun load() {
        mutableState.value = FirstChannelUiState.Loading
        read(quiet = true)
    }

    /** The person asks whether something changed. */
    fun refresh() = read(quiet = false)

    private fun read(quiet: Boolean) {
        if (!isActive || form?.creating == true) return
        val before = page
        if (!quiet && before != null) mutableState.value = before.copy(refresh = FirstChannelRefresh.Working)
        readJob?.cancel()
        readJob = viewModelScope.launch {
            val answer = attempt("studio", "first channel") { ask(channelsToo = before != null) }
            if (!isActive) return@launch
            answer.fold(
                onSuccess = { show(it, quiet) },
                onFailure = { failed(it, quiet) }
            )
        }
    }

    private class Answer(val channels: List<StudioChannel>, val access: CreatorAccess, val standing: AccountStanding)

    private suspend fun ask(channelsToo: Boolean): Answer = coroutineScope {
        val channels = async { if (channelsToo) repository.channels() else emptyList() }
        // Unknown is not a restriction: the server still refuses the channel itself.
        val standing = async { attempt("studio", "account standing") { repository.accountStanding() }.getOrDefault(AccountStanding.GOOD) }
        val access = repository.creatorAccess()
        Answer(channels.await(), access, standing.await())
    }

    private fun show(answer: Answer, quiet: Boolean) {
        access = answer.access
        if (answer.channels.isNotEmpty()) {
            handOver(answer.channels, answer.channels.singleOrNull()?.id)
            return
        }
        val old = page?.step
        val step = when {
            answer.standing == AccountStanding.SUSPENDED -> FirstChannelStep.Suspended
            answer.standing == AccountStanding.PENDING_DELETION || answer.access.pendingDeletion -> FirstChannelStep.PendingDeletion
            !answer.access.canCreateChannel -> notAllowed(another = answer.access.tierHasChannels)
            else -> (old as? FirstChannelStep.Form ?: FirstChannelStep.Form(name)).copy(canUpload = answer.access.canUpload)
        }
        val note = if (!quiet && step == old) FirstChannelRefresh.NothingNew else FirstChannelRefresh.Idle
        mutableState.value = FirstChannelUiState.Page(step, note)
    }

    private fun failed(error: Throwable, quiet: Boolean) {
        val current = page
        mutableState.value = when {
            current == null -> FirstChannelUiState.Failed(error.studioMessage())
            quiet -> current.copy(refresh = FirstChannelRefresh.Idle)
            else -> current.copy(refresh = FirstChannelRefresh.Failed(error.studioMessage()))
        }
    }

    private fun notAllowed(another: Boolean) =
        FirstChannelStep.NotAllowed(access?.upgradeMode?.takeIf { it != UpgradeMode.CLOSED }, another)

    fun rename(value: String) {
        val current = form?.takeIf { !it.creating } ?: return
        name = value.capped()
        update(current.copy(name = name, error = null))
    }

    fun create() {
        val current = form?.takeIf { it.canCreate } ?: return
        if (access?.termsAccepted == false) update(current.copy(askingTerms = true, error = null)) else send(agreed = false)
    }

    /** The Terms are accepted: the channel that waited for them is created. */
    fun termsAccepted() {
        if (form?.askingTerms != true) return
        access = access?.copy(termsAccepted = true)
        send(agreed = true)
    }

    /** Back to the form without agreeing. */
    fun leaveTerms() {
        form?.let { update(it.copy(askingTerms = false)) }
    }

    /** Shows the Terms again after a refusal that came right after agreeing. */
    fun reviewTerms() {
        val current = form?.takeIf { it.canCreate } ?: return
        onTermsRefused()
        update(current.copy(askingTerms = true, error = null))
    }

    private fun send(agreed: Boolean) {
        val current = form?.takeIf { it.canCreate } ?: return
        if (!isActive) return
        readJob?.cancel()
        val wanted = current.name.trim()
        update(current.copy(creating = true, askingTerms = false, error = null))
        viewModelScope.launch {
            val result = attempt("studio", "create channel") { repository.createChannel(wanted) }
            val error = result.exceptionOrNull()
            // The answer to an earlier try may have been lost: then the channel is there, and its name is "taken".
            val found = if (error != null && mayExist(error)) {
                attempt("studio", "channels") { repository.channels() }.getOrNull().orEmpty()
            } else {
                emptyList()
            }
            if (!isActive) return@launch
            val created = result.getOrNull()
            when {
                created != null -> {
                    AunLog.i("studio", "channel created")
                    handOver(listOf(created), created.id)
                }
                found.isNotEmpty() -> {
                    val same = found.firstOrNull { it.name.trim().equals(wanted, ignoreCase = true) } ?: found.singleOrNull()
                    handOver(found, same?.id)
                }
                error != null -> refused(error, agreed)
            }
        }
    }

    private fun mayExist(error: Throwable) = when (error) {
        is StudioError.ChannelRefused -> error.reason == ChannelRefusal.NAME_TAKEN
        is CoreError.NotSignedIn -> false
        else -> true
    }

    private fun refused(error: Throwable, agreed: Boolean) {
        val current = form?.copy(creating = false) ?: return
        fun say(message: Int, fix: FirstChannelError.Fix) = current.copy(error = FirstChannelError(message, fix))
        val step = when ((error as? StudioError.ChannelRefused)?.reason) {
            ChannelRefusal.NOT_ALLOWED -> notAllowed(another = false)
            ChannelRefusal.NO_MORE -> notAllowed(another = true)
            ChannelRefusal.SUSPENDED -> FirstChannelStep.Suspended
            ChannelRefusal.PENDING_DELETION -> FirstChannelStep.PendingDeletion
            ChannelRefusal.NAME_TAKEN -> say(R.string.studio_first_name_taken, FirstChannelError.Fix.NAME)
            ChannelRefusal.NAME_INVALID -> say(R.string.studio_first_name_invalid, FirstChannelError.Fix.NAME)
            ChannelRefusal.NO_PROFILE -> say(R.string.studio_first_no_profile, FirstChannelError.Fix.PROFILE)
            // Refused again right after agreeing: say so, and don't ask in a loop.
            ChannelRefusal.TERMS_REQUIRED -> if (agreed) {
                say(R.string.studio_first_terms_required, FirstChannelError.Fix.TERMS)
            } else {
                onTermsRefused()
                current.copy(askingTerms = true)
            }
            null -> when (error) {
                is CoreError.Network, is CoreError.NotSignedIn -> say(error.studioMessage(), FirstChannelError.Fix.RETRY)
                else -> say(R.string.studio_first_failed, FirstChannelError.Fix.RETRY)
            }
        }
        update(step)
    }

    private fun handOver(channels: List<StudioChannel>, open: String?) {
        onChannels(channels, open)
        // Should the account be without a channel again later, it starts afresh.
        name = ""
        mutableState.value = FirstChannelUiState.Loading
    }

    private fun update(step: FirstChannelStep) {
        mutableState.value = FirstChannelUiState.Page(step)
    }

    /** At most [MAX_NAME] characters, never half of one. */
    private fun String.capped(): String =
        if (length <= MAX_NAME) this else take(if (this[MAX_NAME - 1].isHighSurrogate()) MAX_NAME - 1 else MAX_NAME)

    companion object {
        /** As Studio on Windows and Linux. */
        const val MAX_NAME = 100
    }
}
