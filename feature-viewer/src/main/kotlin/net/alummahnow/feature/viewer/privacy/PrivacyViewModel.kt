package net.alummahnow.feature.viewer.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.BuildBrand
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.R
import net.alummahnow.feature.viewer.ViewerNotice
import net.alummahnow.feature.viewer.noticeFor

data class PrivacyState(
    val exporting: Boolean = false,
    val erasing: Boolean = false,
    val erased: Boolean = false,
    val eraseFailed: Boolean = false
)

/**
 * The website's Settings → Privacy & data for the signed-in account: download the account's data (JSON) and erase
 * it (the account itself stays: it is closed with Delete account). The usage-data switch is the app's own setting.
 */
class PrivacyViewModel(private val repository: ViewerRepository, private val today: () -> LocalDate = LocalDate::now) : ViewModel() {
    private val mutableState = MutableStateFlow(PrivacyState())
    val state: StateFlow<PrivacyState> = mutableState.asStateFlow()
    private val noticeChannel = Channel<ViewerNotice>(Channel.BUFFERED)
    val notices: Flow<ViewerNotice> = noticeChannel.receiveAsFlow()

    /** The export is ready: the app asks where to save it, under this file name. */
    private val saveChannel = Channel<String>(Channel.CONFLATED)
    val saveAs: Flow<String> = saveChannel.receiveAsFlow()
    private var pendingExport: String? = null

    fun export() {
        if (mutableState.value.exporting) return
        mutableState.update { it.copy(exporting = true) }
        viewModelScope.launch {
            runCatching { repository.exportData() }
                .onSuccess { json ->
                    pendingExport = json
                    saveChannel.send(exportFileName(today()))
                }
                .onFailure { e ->
                    mutableState.update { it.copy(exporting = false) }
                    noticeFor(e, "privacy_export")
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_privacy_export_failed))
                }
        }
    }

    /** The place was picked: [write] saves the export there. */
    fun saveExport(write: suspend (String) -> Unit) {
        val json = pendingExport ?: return
        pendingExport = null
        viewModelScope.launch {
            runCatching { write(json) }
                .onSuccess { noticeChannel.send(ViewerNotice.Plain(R.string.viewer_privacy_export_ready)) }
                .onFailure { e ->
                    noticeFor(e, "privacy_export_save")
                    noticeChannel.send(ViewerNotice.Plain(R.string.viewer_privacy_export_failed))
                }
            mutableState.update { it.copy(exporting = false) }
        }
    }

    /** No place was picked: the export is dropped. */
    fun exportCancelled() {
        pendingExport = null
        mutableState.update { it.copy(exporting = false) }
    }

    /** Erases the account's data, following the server's resume tokens until it says it is complete. */
    fun erase() {
        if (mutableState.value.erasing) return
        mutableState.update { it.copy(erasing = true, eraseFailed = false) }
        viewModelScope.launch {
            val done = runCatching {
                var resume: String? = null
                repeat(MAX_ERASE_PASSES) {
                    val pass = repository.eraseData(resume)
                    if (pass.complete) return@runCatching true
                    resume = pass.resumeToken ?: return@runCatching false
                }
                false
            }.onFailure { noticeFor(it, "privacy_erase") }.getOrDefault(false)
            mutableState.update { it.copy(erasing = false, erased = done, eraseFailed = !done) }
        }
    }

    companion object {
        const val MAX_ERASE_PASSES = 50

        /** The web's file name: `<brand>-data-YYYY-MM-DD.json`. */
        fun exportFileName(date: LocalDate) = "${BuildBrand.fileName}-data-$date.json"

        /** Both languages' confirm words: someone reading the page in one language may type the other's. */
        private val CONFIRM_WORDS = setOf("DELETE", "حذف")

        /** The confirm word typed before erasing: the page's own [word], or either language's. */
        fun confirmMatches(typed: String, word: String): Boolean {
            val t = typed.trim()
            return t.equals(word, ignoreCase = true) || CONFIRM_WORDS.any { t.equals(it, ignoreCase = true) }
        }
    }
}
