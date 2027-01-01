package net.alummahnow.design.components

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Something read from the server that [rememberKept] keeps: it says itself how old it is. Without an answer, or with a
 * failure in the place of one, there is nothing to keep, and the way back reads again.
 */
interface KeptReading {
    /** [SystemClock.elapsedRealtime] of the last answer; null while there is none. */
    val readAtMs: Long?
}

/** What one page of the back stack keeps while another page covers it. */
internal class KeptValues : ViewModel() {
    val values = mutableMapOf<List<Any?>, Kept>()

    /** How often [forget] was called for a name: what is on screen under it is made anew too. */
    val rounds = mutableStateMapOf<Any?, Int>()

    fun forget(name: String) {
        values.keys.removeAll { it.firstOrNull() == name }
        rounds[name] = (rounds[name] ?: 0) + 1
    }

    fun usable(id: List<Any?>): Kept? {
        values.values.removeAll { !it.isUsable() }
        return values[id]
    }
}

internal class Kept(val value: Any) {
    private val madeAtMs = SystemClock.elapsedRealtime()

    /** Another page, or another tab of this one, took its place. */
    var isLeft = false

    /** What is on screen is never taken away, however old. Its age counts from the reading, not from when it was left. */
    fun isUsable(): Boolean {
        if (!isLeft) return true
        val sinceMs = if (value is KeptReading) value.readAtMs ?: return false else madeAtMs
        return SystemClock.elapsedRealtime() - sinceMs <= KEPT_MS
    }
}

/**
 * [remember] that also lasts while another page is on top, so Back finds a list as it was left: read, and at its place.
 * What was read over [KEPT_MS] ago is made anew on the way back, and so is a [KeptReading] that failed. The [key] tells it
 * from everything else the page keeps; start it with a name, and put in it whatever the value depends on (the account).
 */
@Composable
fun <T : Any> rememberKept(vararg key: Any?, make: () -> T): T {
    val page = keptValues()
    val id = key.toList()
    val kept = remember(page, id, page.rounds[id.firstOrNull()]) {
        page.usable(id) ?: Kept(make()).also { page.values[id] = it }
    }
    val activity = LocalActivity.current
    DisposableEffect(kept) {
        kept.isLeft = false
        // Turning the device is not leaving the page
        onDispose { kept.isLeft = activity?.isChangingConfigurations != true }
    }
    // The key belongs to one call, which always makes the same type
    @Suppress("UNCHECKED_CAST")
    return kept.value as T
}

/** Throws away all that this page keeps under a name, as a refresh does; what is on screen is read again. */
@Composable
fun rememberForget(): (String) -> Unit = keptValues()::forget

@Composable
private fun keptValues(): KeptValues {
    val owner = LocalViewModelStoreOwner.current
    return if (owner == null) remember { KeptValues() } else viewModel<KeptValues>(owner)
}

/** One answer of the server: [result] is null until it comes. What is there stays when it is read again and that fails. */
class KeptAnswer<T> internal constructor() : KeptReading {
    var result by mutableStateOf<Result<T>?>(null)
        private set
    override var readAtMs: Long? = null
        private set
    internal var read: suspend () -> Result<T> = { error("not composed") }
    internal var tries by mutableIntStateOf(0)
        private set

    /** Try again: the failure goes, and it is read anew. */
    fun retry() {
        result = null
        tries++
    }

    suspend fun refresh() {
        val answer = read()
        if (answer.isSuccess) readAtMs = SystemClock.elapsedRealtime()
        if (answer.isSuccess || result?.isSuccess != true) result = answer
    }

    internal fun isOlderThan(ageMs: Long) = readAtMs?.let { SystemClock.elapsedRealtime() - it >= ageMs } ?: true
}

/**
 * The answer of [read] for the [key], kept as [rememberKept] does. Back shows it at once; when it is older than [freshMs]
 * it is also read again, and the new answer takes its place.
 */
@Composable
fun <T> rememberKeptAnswer(vararg key: Any?, freshMs: Long = KEPT_MS, read: suspend () -> Result<T>): KeptAnswer<T> {
    val answer = rememberKept(*key) { KeptAnswer<T>() }
    answer.read = read
    LaunchedEffect(answer, answer.tries) { if (answer.isOlderThan(freshMs)) answer.refresh() }
    return answer
}

private const val KEPT_MS = 30 * 60 * 1000L
