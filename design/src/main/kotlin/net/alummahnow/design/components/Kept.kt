package net.alummahnow.design.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/** What one page of the back stack keeps while another page covers it. */
internal class KeptValues : ViewModel() {
    val values = mutableMapOf<List<Any?>, Kept>()
}

internal class Kept(val value: Any) {
    var leftAtMs: Long? = null
}

/**
 * [remember] that also lasts while another page is on top, so Back finds a list as it was left: read, and at its place.
 * After [KEPT_MS] away it is made anew, or a page that stays under others for days would never show anything new. The
 * [key] tells it from everything else the page keeps; start it with a name.
 */
@Composable
fun <T : Any> rememberKept(vararg key: Any?, make: () -> T): T {
    val owner = LocalViewModelStoreOwner.current
    val page = if (owner == null) remember { KeptValues() } else viewModel<KeptValues>(owner)
    val id = key.toList()
    val kept = remember(page, id) {
        val old = page.values[id]?.takeUnless { it.leftAtMs?.let { left -> SystemClock.elapsedRealtime() - left > KEPT_MS } == true }
        old ?: Kept(make()).also { page.values[id] = it }
    }
    DisposableEffect(kept) {
        kept.leftAtMs = null
        onDispose { kept.leftAtMs = SystemClock.elapsedRealtime() }
    }
    // The key belongs to one call, which always makes the same type
    @Suppress("UNCHECKED_CAST")
    return kept.value as T
}

/** The answer of [read], null until it comes, read once for the [key] and kept as [rememberKept] does. */
@Composable
fun <T : Any> rememberKeptAnswer(vararg key: Any?, read: suspend () -> T): State<T?> {
    val answer = rememberKept(*key) { mutableStateOf<T?>(null) }
    LaunchedEffect(answer) { if (answer.value == null) answer.value = read() }
    return answer
}

private const val KEPT_MS = 30 * 60 * 1000L
