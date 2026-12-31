package net.alummahnow.feature.viewer.discovery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.design.components.rememberKept

/** A list read page by page. Kept while another page covers it, so Back finds it as it was left. */
internal class PagedItems<T> {
    var items by mutableStateOf(emptyList<T>())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(true)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    private var next: String? = null
    private var isRead = false
    private var wanted: String? = null

    /** Counts what was asked for: the first page, then each More and Try again. */
    var asked by mutableIntStateOf(0)
        private set

    fun more() {
        wanted = next
        isRead = false
        asked++
    }

    fun retry() {
        isRead = false
        asked++
    }

    suspend fun read(key: (T) -> Any, page: suspend (String?) -> Pair<List<T>, String?>) {
        if (isRead) return
        isLoading = true
        hasFailed = false
        try {
            val cursor = wanted
            val (found, following) = page(cursor)
            items = (items + found).distinctBy(key)
            next = following?.takeUnless { it == cursor }
            hasMore = next != null
            isRead = true
        } catch (_: CoreError) {
            hasFailed = true
            isRead = true
        } finally {
            isLoading = false
        }
    }
}

/** The list of [source] (start it with a name): [page] reads the items after a cursor and says the next one. */
@Composable
internal fun <T> rememberPagedItems(
    vararg source: Any?,
    key: (T) -> Any,
    page: suspend (String?) -> Pair<List<T>, String?>
): PagedItems<T> {
    val list = rememberKept(*source) { PagedItems<T>() }
    LaunchedEffect(list, list.asked) { list.read(key, page) }
    return list
}
