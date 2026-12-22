package net.alummahnow.tv

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.DiscoveryHit
import net.alummahnow.core.bridge.catalog.DiscoveryPage
import net.alummahnow.core.bridge.catalog.DiscoveryQuery
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.viewer.DiscoveryFixture
import net.alummahnow.viewer.EmptySearchFixture
import net.alummahnow.viewer.WithFixtureImages
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TvSearchFramesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun englishLight() = shoot(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun englishDark() = shoot(StoreLocale.EN, ThemeMode.DARK)

    @Test fun arabicLight() = shoot(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun arabicDark() = shoot(StoreLocale.AR, ThemeMode.DARK)

    @Test fun emptyEnglishLight() = shootEmpty(StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun emptyEnglishDark() = shootEmpty(StoreLocale.EN, ThemeMode.DARK)

    @Test fun emptyArabicLight() = shootEmpty(StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun emptyArabicDark() = shootEmpty(StoreLocale.AR, ThemeMode.DARK)

    /** Nothing found: the remote goes down from the search field to the first suggested channel. */
    private fun shootEmpty(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        // A TV has no touch: with it, only the field could take the focus.
        lateinit var input: InputModeManager
        compose.setContent {
            input = LocalInputModeManager.current
            WithFixtureImages { TvApp(mode = mode, catalog = EmptySearchFixture()) }
        }
        compose.runOnIdle { assertTrue(input.requestInputMode(InputMode.Keyboard)) }
        compose.onNodeWithText(app.getString(R.string.tv_search)).performKeyInput { pressKey(Key.DirectionCenter) }
        val field = compose.onNodeWithText(app.getString(ViewerR.string.discovery_search))
        field.performTextInput(if (locale == StoreLocale.AR) "زخرفة نحاسية" else "zzqqxx")
        field.performImeAction()
        val channel = DiscoveryFixture.channels.first().label(if (locale == StoreLocale.AR) "ar" else "en")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(channel)).fetchSemanticsNodes().isNotEmpty() }
        val focused = hasText(channel) and isFocused()
        repeat(MAX_PRESSES) {
            if (compose.onAllNodes(focused).fetchSemanticsNodes().isEmpty()) {
                compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            }
        }
        compose.onNodeWithText(channel).assertIsFocused()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_search_empty_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }

    private fun shoot(locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${StoreDevice.TV.qualifiers}")
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addResolveInfoForIntent(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH),
            ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "net.alummahnow.tv.fixture"
                    name = "RecognizerActivity"
                }
            }
        )
        compose.setContent { WithFixtureImages { TvApp(mode = mode, catalog = TvSearchFixture) } }
        compose.onNodeWithText(app.getString(R.string.tv_search)).assertIsFocused().performKeyInput {
            pressKey(Key.DirectionCenter)
        }
        val field = compose.onNodeWithText(app.getString(ViewerR.string.discovery_search))
        field.performTextInput(if (locale == StoreLocale.AR) "القرآن" else "Quran")
        field.performImeAction()
        val title = DiscoveryFixture.videos.first().label(if (locale == StoreLocale.AR) "ar" else "en")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/tv_search_${locale.name.lowercase()}_${mode.name.lowercase()}.png")
    }

    private companion object {
        /** The field, the types, then the suggestions. */
        const val MAX_PRESSES = 4
    }
}

private object TvSearchFixture : CatalogRepository by TemporaryCatalogRepository("https://example.test/") {
    override suspend fun discoverySearch(query: DiscoveryQuery, cursor: String?): DiscoveryPage =
        DiscoveryPage(DiscoveryFixture.videos.map { DiscoveryHit("video", it.id, video = it) })
}
