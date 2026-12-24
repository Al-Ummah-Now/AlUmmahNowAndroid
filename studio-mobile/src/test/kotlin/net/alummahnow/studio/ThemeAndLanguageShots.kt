package net.alummahnow.studio

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.runBlocking
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.components.ThemeAndLanguageSheet
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.channels.AccountSheet
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Theme and language": its row in the account sheet, then its own sheet, over the real Studio shell. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ThemeAndLanguageShots {
    @get:Rule val compose = createComposeRule()

    private val channel = StudioChannel("c1", "Al Ummah Now", mapOf("ar" to "الأمة الآن"), handle = "alummahnow", isMain = true)
    private val contentActions = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    private fun shoot(lang: StoreLocale, mode: ThemeMode, device: StoreDevice, page: String, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifiers}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Shell() }
                    content()
                }
            }
        }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        // Seen without scrolling or pulling the sheet up.
        compose.onNodeWithTag(if (page == "row") "theme-language" else "theme-language-sheet").assertIsDisplayed()
        val l = if (lang == StoreLocale.AR) "ar" else "en"
        val d = if (device == StoreDevice.PHONE) "phone" else "tablet"
        captureScreenRoboImage("src/test/screenshots/theme_language_${page}_${l}_${mode.name.lowercase()}_$d.png")
    }

    /** The account sheet with the rows the app gives it. */
    private fun row(lang: StoreLocale, mode: ThemeMode, device: StoreDevice) {
        val name = if (lang == StoreLocale.AR) "أمينة يوسف" else "Amina Yusuf"
        val account = StudioAccount("u1", name, "amina.yusuf@example.org", null, null, false)
        shoot(lang, mode, device, "row") {
            AccountSheet(
                accounts = listOf(account),
                activeUserId = account.userId,
                channel = channel,
                onSwitchAccount = {},
                onAddAccount = {},
                onSignOut = {},
                onSwitchChannel = {},
                onDismiss = {},
                onAddPasskey = {},
                onOpenUrl = {},
                webHost = "videos.alummahnow.net",
                onDeleteAccount = {},
                onWidgets = {},
                onThemeAndLanguage = {},
                onTelemetryChanged = {}
            )
        }
    }

    private fun sheet(lang: StoreLocale, mode: ThemeMode, device: StoreDevice) {
        val prefs = DisplayPrefsStore(RuntimeEnvironment.getApplication())
        runBlocking { prefs.setTheme(mode) }
        shoot(lang, mode, device, "sheet") { ThemeAndLanguageSheet(prefs, onDismiss = {}) }
    }

    /** Studio as the sheet opens over it: the top bar, the tabs (rail on a tablet) and the Content list. */
    @Composable
    private fun Shell() {
        val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
        Scaffold(
            topBar = {
                StudioTopBar(
                    stringResource(StudioTab.CONTENT.label),
                    identity = if (wide) null else channel,
                    railAligned = wide,
                    onAccount = {}
                )
            }
        ) { padding ->
            StudioHome(
                studioTabs(UserFeatures(setOf(UserFeatures.UPLOAD)), analyticsVisible = true),
                StudioTab.CONTENT,
                onSelect = {},
                modifier = Modifier.padding(padding),
                railHeader = { IdentityButton(channel, onClick = {}) }
            ) {
                ContentScreen(ContentUiState(videos = StudioLibrary.published, loading = false, softDelete = false), contentActions)
            }
        }
    }

    @Test fun rowEnDarkPhone() = row(StoreLocale.EN, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun rowEnDarkTablet() = row(StoreLocale.EN, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun rowEnLightPhone() = row(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun rowEnLightTablet() = row(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    @Test fun rowArDarkPhone() = row(StoreLocale.AR, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun rowArDarkTablet() = row(StoreLocale.AR, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun rowArLightPhone() = row(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun rowArLightTablet() = row(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    @Test fun sheetEnDarkPhone() = sheet(StoreLocale.EN, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun sheetEnDarkTablet() = sheet(StoreLocale.EN, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun sheetEnLightPhone() = sheet(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun sheetEnLightTablet() = sheet(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    @Test fun sheetArDarkPhone() = sheet(StoreLocale.AR, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun sheetArDarkTablet() = sheet(StoreLocale.AR, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun sheetArLightPhone() = sheet(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun sheetArLightTablet() = sheet(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    private companion object {
        const val SETTLE_MS = 500L
    }
}
