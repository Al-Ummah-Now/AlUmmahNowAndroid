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
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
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

/** Share channel as it opens: the account sheet over the real Studio shell (bar, tabs, Content), with its scrim. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class ChannelShareShots {
    @get:Rule val compose = createComposeRule()

    private val channel = StudioChannel("c1", "Al Ummah Now", mapOf("ar" to "الأمة الآن"), handle = "alummahnow", isMain = true)
    private val contentActions = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    private fun shoot(lang: StoreLocale, mode: ThemeMode, device: StoreDevice) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifiers}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val name = if (lang == StoreLocale.AR) "أمينة يوسف" else "Amina Yusuf"
        val account = StudioAccount("u1", name, "amina.yusuf@example.org", null, null, false)
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Shell() }
                    AccountSheet(
                        accounts = listOf(account),
                        activeUserId = account.userId,
                        channel = channel,
                        onSwitchAccount = {},
                        onAddAccount = {},
                        onSignOut = {},
                        onSwitchChannel = {},
                        onDismiss = {},
                        webHost = "videos.alummahnow.net"
                    )
                }
            }
        }
        compose.waitUntil { compose.onAllNodes(hasTestTag("share-channel")).fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        val l = if (lang == StoreLocale.AR) "ar" else "en"
        val d = if (device == StoreDevice.PHONE) "phone" else "tablet"
        captureScreenRoboImage("src/test/screenshots/account_sheet_share_${l}_${mode.name.lowercase()}_$d.png")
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

    @Test fun shareEnDarkPhone() = shoot(StoreLocale.EN, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun shareEnLightPhone() = shoot(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun shareArDarkPhone() = shoot(StoreLocale.AR, ThemeMode.DARK, StoreDevice.PHONE)

    @Test fun shareArLightPhone() = shoot(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.PHONE)

    @Test fun shareEnDarkTablet() = shoot(StoreLocale.EN, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun shareEnLightTablet() = shoot(StoreLocale.EN, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    @Test fun shareArDarkTablet() = shoot(StoreLocale.AR, ThemeMode.DARK, StoreDevice.TABLET_10)

    @Test fun shareArLightTablet() = shoot(StoreLocale.AR, ThemeMode.LIGHT, StoreDevice.TABLET_10)

    private companion object {
        const val SETTLE_MS = 500L
    }
}
