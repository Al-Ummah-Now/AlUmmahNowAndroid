package net.alummahnow.feature.duplicates

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicateBulkPreview
import net.alummahnow.core.bridge.duplicates.DuplicateJobPoller
import net.alummahnow.core.bridge.duplicates.DuplicatePlaylistCollectionType
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Compose UI flow tests for Studio Duplicates, Compare, Bulk confirm, Trash, Playlist cleanup, and Arabic RTL. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class DuplicatesUiFlowTest {
    @get:Rule val compose = createComposeRule()

    private fun instantPoller(repo: DuplicatesRepository) =
        DuplicateJobPoller(fetchJob = repo::getJob, sleep = {}, jitterFraction = { 1.0 })

    @Test
    fun studioDuplicatesFilterCompareRemoveAndTrashRestoreFlow() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val repo = DemoDuplicatesRepository()
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))

        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                StudioDuplicatesRoute(viewModel = vm)
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-group-grp-exact-1").fetchSemanticsNodes().isNotEmpty()
        }

        // Filter to Exact only -> likely & possible disappear
        compose.onNodeWithTag("dup-filter-exact").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-group-grp-likely-1").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithTag("dup-group-grp-exact-1").assertIsDisplayed()

        // Open compare screen for exact group
        compose.onNodeWithTag("dup-compare-grp-exact-1").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("duplicates-compare-screen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Compare videos").assertIsDisplayed()
        compose.onNodeWithTag("compare-card-v4").assertExists()
        compose.onNodeWithTag("compare-card-v4-dup").assertExists()

        // Move selected duplicates to trash via confirmation dialog
        compose.onNodeWithTag("compare-move-to-trash").performClick()
        compose.onNodeWithTag("confirm-dialog").assertIsDisplayed()
        compose.onNodeWithTag("confirm-ok").performClick()

        // Returns to list and exact group is gone
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("studio-duplicates-screen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-group-grp-exact-1").fetchSemanticsNodes().isEmpty()
        }

        // Switch to Trash tab and restore a video
        compose.onNodeWithTag("dup-tab-trash").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-trash-v5-dup").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("dup-restore-v5-dup").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-trash-v5-dup").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun bulkConfirmationShowsServerCountsAndZeroMatchDisablesConfirm() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val repo = DemoDuplicatesRepository()
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))

        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                StudioDuplicatesRoute(viewModel = vm)
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-bulk-remove").fetchSemanticsNodes().isNotEmpty()
        }

        // Open bulk confirmation with exact matches present
        compose.onNodeWithTag("dup-bulk-remove").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("bulk-preview-counts").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("bulk-confirm-ok").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-group-grp-exact-1").fetchSemanticsNodes().isEmpty()
        }

        // Open bulk confirmation again -> zero exact matches left, confirm button disabled
        compose.onNodeWithTag("dup-bulk-remove").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("bulk-zero-match").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("bulk-confirm-ok").assertIsNotEnabled()
        compose.onNodeWithTag("bulk-cancel").performClick()
    }

    @Test
    fun playlistDuplicatesRemoveFlowReachesEmptyState() {
        RuntimeEnvironment.setQualifiers("en-ldltr-w411dp-h891dp-port-xxhdpi")
        val repo = DemoDuplicatesRepository()
        val vm = PlaylistDuplicatesViewModel(
            repository = repo,
            collectionType = DuplicatePlaylistCollectionType.WATCH_LATER,
            collectionId = DuplicatesRepository.WATCH_LATER_COLLECTION_ID,
            collectionTitle = "Watch later",
            poller = instantPoller(repo)
        )

        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                PlaylistDuplicatesRoute(viewModel = vm, onBack = {})
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("playlist-dup-group-v1").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("playlist-dup-remove-submit").performClick()
        compose.onNodeWithTag("confirm-ok").performClick()

        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText("No repeated entries found").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun arabicLocaleUsesExactContractStringsAndEasternArabicDigitsOnly() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl-w411dp-h891dp-port-xxhdpi")
        val repo = DemoDuplicatesRepository()
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))

        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                StudioDuplicatesRoute(viewModel = vm)
            }
        }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("dup-group-grp-exact-1").fetchSemanticsNodes().isNotEmpty()
        }

        compose.onNodeWithText("افحص الآن").assertIsDisplayed()
        compose.onNodeWithText("سلة المحذوفات").assertIsDisplayed()
        compose.onNodeWithText("إزالة جميع النسخ المطابقة").assertIsDisplayed()
        compose.onNodeWithText("تلاوة سورة الكهف").assertIsDisplayed()

        // Group card member count uses Arabic-Indic digit (٣) with zero ASCII digits
        compose.onAllNodesWithText("٣ مرئيات", substring = true).assertCountEquals(1)
        assertTrue(compose.onAllNodesWithText("3", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun zeroMatchBulkPreviewDoesNotEnableConfirmInArabic() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl-w411dp-h891dp-port-xxhdpi")
        val backing = DemoDuplicatesRepository(initialGroups = emptyList())
        val repo = object : DuplicatesRepository by backing {
            override suspend fun previewBulkRemove(channelId: String?, idempotencyKey: String) =
                DuplicateBulkPreview(null, 0, 0, null)
        }
        val vm = StudioDuplicatesViewModel(repo, poller = instantPoller(repo))
        compose.setContent { AunTheme(mode = ThemeMode.DARK) { StudioDuplicatesRoute(viewModel = vm) } }
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText("لم نجد مرئيات مكرّرة").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("dup-bulk-remove").performClick()
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithTag("bulk-zero-match").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("bulk-confirm-ok").assertIsNotEnabled()
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
