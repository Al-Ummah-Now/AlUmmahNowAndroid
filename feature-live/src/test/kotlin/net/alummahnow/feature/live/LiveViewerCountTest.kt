package net.alummahnow.feature.live

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Live viewer counts follow the platform rule: exact below 1,000, compact and cut from 1,000 («٣٫٤ ألف», "3.4K"). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class LiveViewerCountTest {
    @get:Rule val compose = createComposeRule()

    private fun card(qualifiers: String, viewers: Long) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        compose.setContent {
            AunTheme(mode = ThemeMode.DARK) {
                LiveCard(LiveStream("s", "T", LiveStatus.LIVE, channelName = "Bayan", viewers = viewers), onClick = {})
            }
        }
    }

    @Test fun `English card compacts 3480 to 3_4K`() {
        card("en-ldltr", 3_480)
        compose.onNodeWithText("Watching now: 3.4K", substring = true).assertExists()
    }

    @Test fun `Arabic card compacts 3480 to 3_4 thousand`() {
        card("ar-ldrtl", 3_480)
        compose.onNodeWithText("المشاهدون الآن: ٣٫٤ ألف", substring = true).assertExists()
    }

    @Test fun `Arabic card keeps 999 exact`() {
        card("ar-ldrtl", 999)
        compose.onNodeWithText("المشاهدون الآن: ٩٩٩", substring = true).assertExists()
    }

    @Test fun `English card shows millions as M`() {
        card("en-ldltr", 1_200_000)
        compose.onNodeWithText("Watching now: 1.2M", substring = true).assertExists()
    }
}
