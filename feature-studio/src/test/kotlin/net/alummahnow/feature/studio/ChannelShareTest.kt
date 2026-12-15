package net.alummahnow.feature.studio

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.channels.AccountSheetContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Share channel in Studio's account sheet: the web's channel link through the Android share sheet. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ChannelShareTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `Arabic Share channel opens the share sheet with the channel's Arabic short link`() {
        RuntimeEnvironment.setQualifiers("${Lang.AR.qualifier}-${Device.PHONE.qualifier}")
        compose.setContent { AunTheme(mode = ThemeMode.DARK) { sheet() } }
        compose.onNodeWithTag("share-channel").performClick()

        val chooser = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("https://alummahnow.link/@seerah?lang=ar", send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals("السيرة", send.getStringExtra(Intent.EXTRA_SUBJECT))
    }

    @Test
    fun `the row says Share channel in Arabic`() {
        RuntimeEnvironment.setQualifiers("${Lang.AR.qualifier}-${Device.PHONE.qualifier}")
        compose.setContent { AunTheme(mode = ThemeMode.DARK) { sheet() } }
        compose.onNodeWithTag("share-channel").assertTextEquals("مشاركة القناة", includeEditableText = false)
    }

    @Test fun shareEnDarkPhone() = shoot("account_sheet_share", Lang.EN, ThemeMode.DARK, content = { sheet() })

    @Test fun shareEnLightPhone() = shoot("account_sheet_share", Lang.EN, ThemeMode.LIGHT, content = { sheet() })

    @Test fun shareArDarkPhone() = shoot("account_sheet_share", Lang.AR, ThemeMode.DARK, content = { sheet() })

    @Test fun shareArLightPhone() = shoot("account_sheet_share", Lang.AR, ThemeMode.LIGHT, content = { sheet() })

    @Test fun shareEnDarkTablet() = shoot("account_sheet_share", Lang.EN, ThemeMode.DARK, Device.TABLET) { sheet() }

    @Test fun shareEnLightTablet() = shoot("account_sheet_share", Lang.EN, ThemeMode.LIGHT, Device.TABLET) { sheet() }

    @Test fun shareArDarkTablet() = shoot("account_sheet_share", Lang.AR, ThemeMode.DARK, Device.TABLET) { sheet() }

    @Test fun shareArLightTablet() = shoot("account_sheet_share", Lang.AR, ThemeMode.LIGHT, Device.TABLET) { sheet() }

    /** The sheet as it opens over Studio: the channel, Share channel, then the accounts. */
    @Composable
    private fun sheet() {
        Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            ) {
                val arabic = LocalLayoutDirection.current == LayoutDirection.Rtl
                AccountSheetContent(
                    accounts = listOf(if (arabic) sampleAccount.copy(displayName = "أمينة يوسف") else sampleAccount),
                    activeUserId = sampleAccount.userId,
                    channel = sampleChannels[0],
                    onSwitchAccount = {},
                    onAddAccount = {},
                    onRequestSignOut = {},
                    onSwitchChannel = {},
                    onDismiss = {},
                    webHost = "videos.alummahnow.net"
                )
            }
        }
    }
}
