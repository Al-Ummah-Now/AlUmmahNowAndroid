package net.alummahnow.admin

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import net.alummahnow.admin.queue.QueueScreen
import net.alummahnow.admin.queue.QueueUiState
import net.alummahnow.core.bridge.admin.ReviewTab
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The list that needs a person stays in the row beside the chosen one, down to the narrowest phone. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class QueueTabsTest {
    @get:Rule val rule = createComposeRule()

    private fun show(tab: ReviewTab, qualifiers: String, fontScale: Float = 1f) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        rule.setContent {
            AunTheme {
                QueueScreen(
                    QueueUiState(tab, loading = false), myUserId = "me", now = Instant.EPOCH,
                    onTab = {}, onQuery = {}, onOpen = {}, onReverse = {}, onRefresh = {}, onLoadMore = {}
                )
            }
        }
    }

    private fun bothShown(tab: ReviewTab) {
        rule.onNodeWithTag("tab-${ReviewTab.ACTION_NEEDED.wire}").assertIsDisplayed()
        rule.onNodeWithTag("tab-${tab.wire}").assertIsDisplayed()
        rule.onNodeWithTag("tab-more").assertIsDisplayed()
    }

    private fun spoken(tab: ReviewTab): String? = rule.onNodeWithTag("tab-${tab.wire}").fetchSemanticsNode()
        .config.getOrNull(SemanticsProperties.ContentDescription)?.single()

    @Test fun `passed on the narrowest phone, English`() {
        show(ReviewTab.PASSED, "en-ldltr-w320dp-h640dp-port-xhdpi")
        bothShown(ReviewTab.PASSED)
        assertEquals("Passed automatically", spoken(ReviewTab.PASSED))
    }

    @Test fun `passed on the narrowest phone, Arabic`() {
        show(ReviewTab.PASSED, "ar-ldrtl-w320dp-h640dp-port-xhdpi")
        bothShown(ReviewTab.PASSED)
        assertEquals("اجتازت الفحص تلقائيًا", spoken(ReviewTab.PASSED))
    }

    @Test fun `recorded on the narrowest phone, English`() {
        show(ReviewTab.RECORDED, "en-ldltr-w320dp-h640dp-port-xhdpi")
        bothShown(ReviewTab.RECORDED)
        assertEquals("Only recorded", spoken(ReviewTab.RECORDED))
    }

    @Test fun `recorded on the narrowest phone, Arabic`() {
        show(ReviewTab.RECORDED, "ar-ldrtl-w320dp-h640dp-port-xhdpi")
        bothShown(ReviewTab.RECORDED)
    }

    @Test fun `decided on the narrowest phone, Arabic`() {
        show(ReviewTab.HISTORY, "ar-ldrtl-w320dp-h640dp-port-xhdpi")
        bothShown(ReviewTab.HISTORY)
    }

    @Test fun `the full name where it fits`() {
        show(ReviewTab.PASSED, "en-ldltr-w411dp-h891dp-port-xhdpi")
        bothShown(ReviewTab.PASSED)
        assertNull(spoken(ReviewTab.PASSED))
    }

    @Test fun `larger text on an ordinary phone`() {
        show(ReviewTab.PASSED, "en-ldltr-w411dp-h891dp-port-xhdpi", fontScale = 1.3f)
        bothShown(ReviewTab.PASSED)
    }
}
