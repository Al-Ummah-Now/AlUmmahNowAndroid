package net.alummahnow.admin.board

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Duration
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminHttp
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.ReviewError

/** Why something could not be read or done. */
enum class AdminFailure {
    OFFLINE,
    FORBIDDEN,
    SIGNED_OUT,
    PASSKEY,
    MISSING,
    OFF,
    SERVER;

    /** What a person may no longer see goes away at once, and so does what has been switched off. */
    val endsOld: Boolean get() = this == FORBIDDEN || this == SIGNED_OUT || this == PASSKEY || this == OFF

    companion object {
        private const val HTTP_FORBIDDEN = 403

        fun of(error: Throwable): AdminFailure = when (error) {
            is ReviewError.Offline, is CoreError.Network -> OFFLINE
            is ReviewError.NotStaff -> FORBIDDEN
            is ReviewError.PasskeyRequired -> PASSKEY
            is CoreError.NotSignedIn -> SIGNED_OUT
            is CoreError.NotFound -> MISSING
            is CoreError.Unavailable -> if (error.reason == AdminHttp.FEATURE_OFF) OFF else SERVER
            is CoreError.Http -> if (error.code == HTTP_FORBIDDEN) FORBIDDEN else SERVER
            is AdminRefusal -> of(error)
            else -> SERVER
        }

        private fun of(refusal: AdminRefusal): AdminFailure = when {
            refusal.code == "passkey_required" -> PASSKEY
            refusal.itemHasChanged -> MISSING
            else -> SERVER
        }
    }
}

/** Something read from the server: the last good answer stays while it is read again or when that fails. */
class Fetched<T : Any>(private val clock: () -> Instant, private val onFailure: (AdminFailure) -> Unit) {
    var value by mutableStateOf<T?>(null)
        private set
    var failure by mutableStateOf<AdminFailure?>(null)
        private set
    var readAt by mutableStateOf<Instant?>(null)
        private set
    private var asked = 0

    /**
     * The newest call wins: an answer that comes after a later question is dropped. Without [keepsOld] the last answer goes away when
     * this one fails, because it is about something else.
     */
    suspend fun load(keepsOld: Boolean = true, read: suspend () -> T) {
        asked += 1
        val mine = asked
        val answer = runCatching { read() }
        // Leaving a page cancels its reading; that is not a failure to show.
        answer.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        if (mine != asked) return
        answer.onSuccess {
            value = it
            failure = null
            readAt = clock()
        }.onFailure {
            val why = AdminFailure.of(it)
            AunLog.w("admin", "reading failed", "why" to why.name, "type" to it.javaClass.simpleName)
            failure = why
            if (why.endsOld || !keepsOld) value = null
            onFailure(why)
        }
    }

    /** Forgets the answer, and drops one that is on its way. */
    fun clear() {
        asked += 1
        value = null
        failure = null
        readAt = null
    }

    /** Never read, read more than [seconds] ago, or not brought up to date by the last try. */
    fun isOlderThan(seconds: Long): Boolean =
        failure != null || (readAt?.let { Duration.between(it, clock()).seconds >= seconds } ?: true)
}

/**
 * Something a person asks the server to do. One at a time; nothing on the screen changes until the server has taken it, and what it
 * refuses says why beside what it was about.
 */
class ServerAction(private val onFailure: (AdminFailure) -> Unit) {
    /** [id] is what it was about, [name] a code of [BoardCodes.REFUSED]. */
    data class Refusal(val id: String, val name: String)

    /** What is on its way. */
    var sending by mutableStateOf<String?>(null)
        private set
    var refusal by mutableStateOf<Refusal?>(null)
        private set

    /** Asks for a new sign-in; true when it was given. */
    var signInAgain: suspend () -> Boolean = { false }
    var isOffline: () -> Boolean = { false }

    fun forgetRefusal() {
        refusal = null
    }

    /**
     * What the server answered, or null when it did not take it. [readAgain] runs when the thing may have changed meanwhile, so that the
     * page shows it as it is now.
     */
    suspend fun <T : Any> run(id: String, readAgain: suspend () -> Unit = {}, work: suspend () -> T): T? {
        if (sending != null) return null
        refusal = null
        if (isOffline()) {
            refusal = Refusal(id, "offline")
            return null
        }
        sending = id
        try {
            val answer = runCatching { work() }
                .recoverCatching { if (it is ReviewError.StepUpRequired && signInAgain()) work() else throw it }
            val error = answer.exceptionOrNull() ?: return answer.getOrNull()
            if (error is CancellationException) throw error
            refuse(id, error, readAgain)
            return null
        } finally {
            sending = null
        }
    }

    private suspend fun refuse(id: String, error: Throwable, readAgain: suspend () -> Unit) {
        val failure = AdminFailure.of(error)
        val name = when {
            error is AdminRefusal -> error.code
            error is ReviewError.StepUpRequired -> "signIn"
            error is CoreError.NotFound -> "gone"
            failure == AdminFailure.PASSKEY -> "passkey_required"
            // The server may have taken it although nothing came back.
            failure == AdminFailure.OFFLINE -> "unconfirmed"
            failure == AdminFailure.FORBIDDEN -> "forbidden"
            else -> "failed"
        }
        AunLog.w("admin", "an action was refused", "why" to name)
        refusal = Refusal(id, name)
        if (failure == AdminFailure.SIGNED_OUT) onFailure(failure)
        if (failure == AdminFailure.OFFLINE || failure == AdminFailure.MISSING) readAgain()
    }
}
