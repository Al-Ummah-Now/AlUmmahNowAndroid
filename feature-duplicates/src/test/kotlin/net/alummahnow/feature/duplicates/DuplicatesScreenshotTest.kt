package net.alummahnow.feature.duplicates

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicateBulkPreview
import net.alummahnow.core.bridge.duplicates.DuplicateGroupSummary
import net.alummahnow.core.bridge.duplicates.DuplicateJob
import net.alummahnow.core.bridge.duplicates.DuplicateJobKind
import net.alummahnow.core.bridge.duplicates.DuplicateJobStatus
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Signed-in screenshots across phone and tablet, dark (and light for main list), English (LTR) and Arabic (RTL).
 * Covers ready, compare, trash, bulk confirmation, Studio playlist editor, Viewer library, and loading/empty/error/job states.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DuplicatesScreenshotTest {
    private enum class Lang(val qualifier: String) { EN("en-ldltr"), AR("ar-ldrtl") }

    private enum class Device(val qualifier: String) {
        PHONE("w411dp-h891dp-port-xxhdpi"),
        TABLET("w1280dp-h800dp-land-xhdpi")
    }

    private val defaultGroups = DemoDuplicatesRepository.defaultGroups()
    private val defaultSummaries = defaultGroups.map { g ->
        DuplicateGroupSummary(
            id = g.id,
            revision = g.revision,
            confidence = g.confidence,
            signals = g.signals,
            suggestedKeeperId = g.suggestedKeeperId,
            pinnedKeeperId = g.pinnedKeeperId,
            keeper = g.keeper,
            channels = g.channels,
            memberCount = g.members.size,
            crossChannel = g.crossChannel,
            canRemove = g.canRemove
        )
    }
    private val defaultTrash = DemoDuplicatesRepository.defaultTrash()
    private val channels = listOf(
        StudioChannel("c1", "Al Ummah Now", mapOf("ar" to "الأمة الآن"), isMain = true),
        StudioChannel("c2", "Seerah", mapOf("ar" to "السيرة"))
    )
    private val noopStudio = StudioDuplicatesActions()

    private fun shoot(
        name: String,
        lang: Lang,
        mode: ThemeMode = ThemeMode.DARK,
        device: Device = Device.PHONE,
        content: @Composable () -> Unit
    ) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifier}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val file = "src/test/screenshots/${name}_${lang.name.lowercase()}_${mode.name.lowercase()}_${device.name.lowercase()}.png"
        captureRoboImage(file) {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        content()
                    }
                }
            }
        }
    }

    @Composable
    private fun SignedInShell(title: String, body: @Composable () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            FanousHeaderBar { FanousHeaderTitle(title, Modifier.weight(1f), large = true) }
            Box(Modifier.weight(1f)) { body() }
        }
    }

    @Composable
    private fun studioContentTitle(): String =
        if (net.alummahnow.design.format.currentLocale().language == "ar") "المحتوى" else "Content"

    private fun groupsState() = StudioDuplicatesUiState(
        availableChannels = channels,
        selectedChannelId = null,
        groups = defaultSummaries,
        lastScannedAt = "2026-12-12T10:15:00Z",
        canBulkRemove = true
    )

    private fun compareState() = StudioDuplicatesUiState(
        activeGroup = defaultGroups.first().let { g -> g.copy(members = g.members.take(2)) },
        selectedRemoveIds = setOf("v4-dup")
    )

    private fun trashState() = StudioDuplicatesUiState(
        section = DuplicatesSection.TRASH,
        trash = defaultTrash,
        lastScannedAt = "2026-12-12T10:15:00Z"
    )

    private fun bulkState() = groupsState().copy(
        bulkPreview = BulkPreviewState.Ready(
            DuplicateBulkPreview(previewId = "prev-1", groupCount = 1, videoCount = 2, expiresAt = "2026-12-12T10:33:00Z")
        )
    )

    private fun activeScanState() = groupsState().copy(
        activeJobs = listOf(
            DuplicateJob(
                id = "job-scan-1",
                kind = DuplicateJobKind.SCAN,
                status = DuplicateJobStatus.RUNNING,
                createdAt = "2026-12-12T10:20:00Z",
                processed = 3,
                total = 5
            )
        )
    )

    private fun failedJobState() = groupsState().copy(
        failedJob = FailedDuplicateJob(
            job = DuplicateJob(
                id = "job-fail-1",
                kind = DuplicateJobKind.REMOVE,
                status = DuplicateJobStatus.FAILED,
                createdAt = "2026-12-12T10:20:00Z"
            ),
            errorRes = R.string.dup_err_service_unavailable
        )
    )

    private fun playlistDuplicatesState(
        type: DuplicatePlaylistCollectionType,
        titleEn: String,
        titleAr: String,
        lang: Lang
    ): PlaylistDuplicatesUiState {
        val items = DemoDuplicatesRepository.defaultPlaylistDuplicates()[
            type to if (type == DuplicatePlaylistCollectionType.CHANNEL) "p1" else "personal-1"
        ].orEmpty()
        return PlaylistDuplicatesUiState(
            collectionType = type,
            collectionId = if (type == DuplicatePlaylistCollectionType.CHANNEL) "p1" else "personal-1",
            collectionTitle = if (lang == Lang.AR) titleAr else titleEn,
            groups = items,
            revision = "pl-rev-1",
            keepersByVideo = items.associate { it.videoId to it.suggestedKeeperEntryId },
            removalsByVideo = items.associate { g ->
                g.videoId to
                    g.entries.filter { it.id != g.suggestedKeeperEntryId }.map { it.id }.toSet()
            }
        )
    }

    // --- Studio › Content › Duplicates (groups list) ---

    @Test fun groupsPhoneEnDark() = shoot("dup_groups", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    @Test fun groupsPhoneArDark() = shoot("dup_groups", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    @Test fun groupsPhoneEnLight() = shoot("dup_groups", Lang.EN, ThemeMode.LIGHT, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    @Test fun groupsPhoneArLight() = shoot("dup_groups", Lang.AR, ThemeMode.LIGHT, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    @Test fun groupsTabletEnDark() = shoot("dup_groups", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    @Test fun groupsTabletArDark() = shoot("dup_groups", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(groupsState(), noopStudio) }
    }

    // --- Studio › Content › Duplicates › Compare videos ---

    @Test fun comparePhoneEnDark() = shoot("dup_compare", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(compareState(), noopStudio) }
    }

    @Test fun comparePhoneArDark() = shoot("dup_compare", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(compareState(), noopStudio) }
    }

    @Test fun compareTabletEnDark() = shoot("dup_compare", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(compareState(), noopStudio) }
    }

    @Test fun compareTabletArDark() = shoot("dup_compare", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(compareState(), noopStudio) }
    }

    // --- Studio › Content › Duplicates › Trash ---

    @Test fun trashPhoneEnDark() = shoot("dup_trash", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(trashState(), noopStudio) }
    }

    @Test fun trashPhoneArDark() = shoot("dup_trash", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(trashState(), noopStudio) }
    }

    @Test fun trashTabletEnDark() = shoot("dup_trash", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(trashState(), noopStudio) }
    }

    @Test fun trashTabletArDark() = shoot("dup_trash", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(trashState(), noopStudio) }
    }

    // --- Bulk exact confirm dialog ---

    @Test fun bulkConfirmPhoneEnDark() = shoot("dup_bulk_confirm", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(bulkState(), noopStudio) }
    }

    @Test fun bulkConfirmPhoneArDark() = shoot("dup_bulk_confirm", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(bulkState(), noopStudio) }
    }

    // --- Empty / Loading / Error / Active scan / Failed job states ---

    @Test fun emptyPhoneEnDark() = shoot("dup_empty", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(lastScannedAt = "2026-12-12T10:15:00Z"), noopStudio)
        }
    }

    @Test fun emptyPhoneArDark() = shoot("dup_empty", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(lastScannedAt = "2026-12-12T10:15:00Z"), noopStudio)
        }
    }

    @Test fun loadingPhoneEnDark() = shoot("dup_loading", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(groupsLoading = true), noopStudio)
        }
    }

    @Test fun loadingPhoneArDark() = shoot("dup_loading", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(groupsLoading = true), noopStudio)
        }
    }

    @Test fun errorPhoneEnDark() = shoot("dup_error", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(groupsError = R.string.dup_err_service_unavailable), noopStudio)
        }
    }

    @Test fun errorPhoneArDark() = shoot("dup_error", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) {
            StudioDuplicatesScreen(StudioDuplicatesUiState(groupsError = R.string.dup_err_service_unavailable), noopStudio)
        }
    }

    @Test fun activeScanPhoneEnDark() = shoot("dup_scanning", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(activeScanState(), noopStudio) }
    }

    @Test fun activeScanPhoneArDark() = shoot("dup_scanning", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(activeScanState(), noopStudio) }
    }

    @Test fun failedJobPhoneEnDark() = shoot("dup_failed_job", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(failedJobState(), noopStudio) }
    }

    @Test fun failedJobPhoneArDark() = shoot("dup_failed_job", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(studioContentTitle()) { StudioDuplicatesScreen(failedJobState(), noopStudio) }
    }

    // --- Studio playlist editor › Find duplicates ---

    private val studioPlaylists = listOf(
        StudioPlaylist("p1", "Tafsir series", true, mapOf("ar" to "سلسلة التفسير")),
        StudioPlaylist("p2", "Quran recitations", false, mapOf("ar" to "تلاوات قرآنية"))
    )

    @Test fun studioPlaylistsPhoneEnDark() = shoot("dup_studio_playlists", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(stringResource(R.string.dup_playlists_tab)) {
            StudioPlaylistsScreen(studioPlaylists, loading = false, errorRes = null, duplicatesEnabled = true, onRetry = {
            }, onFindDuplicates = {})
        }
    }

    @Test fun studioPlaylistsPhoneArDark() = shoot("dup_studio_playlists", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        SignedInShell(stringResource(R.string.dup_playlists_tab)) {
            StudioPlaylistsScreen(studioPlaylists, loading = false, errorRes = null, duplicatesEnabled = true, onRetry = {
            }, onFindDuplicates = {})
        }
    }

    @Test fun studioPlaylistEntriesTabletEnDark() = shoot("dup_studio_playlist_entries", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(stringResource(R.string.dup_playlists_tab)) {
            PlaylistDuplicatesScreen(
                state = playlistDuplicatesState(DuplicatePlaylistCollectionType.CHANNEL, "Tafsir series", "سلسلة التفسير", Lang.EN),
                onBack = {
                },
                onRetry = {
                },
                onLoadMore = {
                },
                onChooseKeeper = { _, _ -> },
                onToggleRemove = { _, _ -> },
                onRemoveSelected = {},
                onRetryFailedJob = {}
            )
        }
    }

    @Test fun studioPlaylistEntriesTabletArDark() = shoot("dup_studio_playlist_entries", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        SignedInShell(stringResource(R.string.dup_playlists_tab)) {
            PlaylistDuplicatesScreen(
                state = playlistDuplicatesState(DuplicatePlaylistCollectionType.CHANNEL, "Tafsir series", "سلسلة التفسير", Lang.AR),
                onBack = {
                },
                onRetry = {
                },
                onLoadMore = {
                },
                onChooseKeeper = { _, _ -> },
                onToggleRemove = { _, _ -> },
                onRemoveSelected = {},
                onRetryFailedJob = {}
            )
        }
    }

    // --- Viewer library & Remove duplicates ---

    private val viewerLibrary = ViewerLibraryUiState(
        featureEnabled = true,
        collections = DemoDuplicatesRepository.defaultViewerCollections()
    )

    @Test fun viewerLibraryPhoneEnDark() = shoot("dup_viewer_library", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        ViewerLibraryScreen(viewerLibrary, onBack = {}, onRetry = {}, onRemoveDuplicates = {})
    }

    @Test fun viewerLibraryPhoneArDark() = shoot("dup_viewer_library", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        ViewerLibraryScreen(viewerLibrary, onBack = {}, onRetry = {}, onRemoveDuplicates = {})
    }

    @Test fun viewerLibraryTabletEnDark() = shoot("dup_viewer_library", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        ViewerLibraryScreen(viewerLibrary, onBack = {}, onRetry = {}, onRemoveDuplicates = {})
    }

    @Test fun viewerLibraryTabletArDark() = shoot("dup_viewer_library", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        ViewerLibraryScreen(viewerLibrary, onBack = {}, onRetry = {}, onRemoveDuplicates = {})
    }

    @Test fun viewerPlaylistPhoneEnDark() = shoot("dup_viewer_playlist", Lang.EN, ThemeMode.DARK, Device.PHONE) {
        PlaylistDuplicatesScreen(
            state = playlistDuplicatesState(DuplicatePlaylistCollectionType.PERSONAL, "Quiet reflections", "تأملات هادئة", Lang.EN),
            onBack = {
            },
            onRetry = {
            },
            onLoadMore = {
            },
            onChooseKeeper = { _, _ -> },
            onToggleRemove = { _, _ -> },
            onRemoveSelected = {},
            onRetryFailedJob = {}
        )
    }

    @Test fun viewerPlaylistPhoneArDark() = shoot("dup_viewer_playlist", Lang.AR, ThemeMode.DARK, Device.PHONE) {
        PlaylistDuplicatesScreen(
            state = playlistDuplicatesState(DuplicatePlaylistCollectionType.PERSONAL, "Quiet reflections", "تأملات هادئة", Lang.AR),
            onBack = {
            },
            onRetry = {
            },
            onLoadMore = {
            },
            onChooseKeeper = { _, _ -> },
            onToggleRemove = { _, _ -> },
            onRemoveSelected = {},
            onRetryFailedJob = {}
        )
    }

    @Test fun viewerPlaylistTabletEnDark() = shoot("dup_viewer_playlist", Lang.EN, ThemeMode.DARK, Device.TABLET) {
        PlaylistDuplicatesScreen(
            state = playlistDuplicatesState(DuplicatePlaylistCollectionType.PERSONAL, "Quiet reflections", "تأملات هادئة", Lang.EN),
            onBack = {
            },
            onRetry = {
            },
            onLoadMore = {
            },
            onChooseKeeper = { _, _ -> },
            onToggleRemove = { _, _ -> },
            onRemoveSelected = {},
            onRetryFailedJob = {}
        )
    }

    @Test fun viewerPlaylistTabletArDark() = shoot("dup_viewer_playlist", Lang.AR, ThemeMode.DARK, Device.TABLET) {
        PlaylistDuplicatesScreen(
            state = playlistDuplicatesState(DuplicatePlaylistCollectionType.PERSONAL, "Quiet reflections", "تأملات هادئة", Lang.AR),
            onBack = {
            },
            onRetry = {
            },
            onLoadMore = {
            },
            onChooseKeeper = { _, _ -> },
            onToggleRemove = { _, _ -> },
            onRemoveSelected = {},
            onRetryFailedJob = {}
        )
    }
}
