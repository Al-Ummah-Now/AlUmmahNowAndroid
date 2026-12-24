package net.alummahnow.studio

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AppTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.account.profile.ProfilePrompt
import net.alummahnow.feature.studio.widgets.StudioWidgetsActivity
import net.alummahnow.feature.upload.UploadScheduler
import net.alummahnow.push.AppPushNotifications

class MainActivity : ComponentActivity() {
    /** OAuth redirects (`<scheme>://auth/callback?...`), delivered once each. */
    private val redirects = Channel<String>(Channel.BUFFERED)

    /** Studio pages opened from an App Link (`/app/studio/…`, `/{en,ar}/studio/…`), delivered once each. */
    private val links = Channel<String>(Channel.BUFFERED)

    /** The device's main language, or the one picked for the app here or in Android's settings. */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        val container = (application as StudioApplication).container
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { container.widgets.whileOpen() } }
        setContent {
            // Fanous brand colours only: no Material You dynamic colour. The site theme is the one the websites show.
            AppTheme(container.displayPrefs, container.siteTheme) {
                val active by container.session.active.collectAsStateWithLifecycle()
                val profileSetup = remember(active?.userId) { active?.userId?.let(container::profileSetupFor) }
                var profileAsked by remember(active?.userId) { mutableIntStateOf(0) }
                ProfilePrompt(active, profileSetup, asked = profileAsked)
                StudioApp(
                    container = container,
                    redirects = redirects.receiveAsFlow(),
                    links = links.receiveAsFlow(),
                    openInBrowser = ::openInCustomTab,
                    onCreateProfile = { profileAsked++ },
                    onWidgets = { choice -> startActivity(StudioWidgetsActivity.intent(this, choice)) }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            lifecycleScope.launch {
                val app = application as StudioApplication
                val saved = withContext(Dispatchers.IO) { app.hasSavedUploads() }
                if (saved && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    UploadScheduler.recover(this@MainActivity)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        // A push tap carries its site path as an extra (FCM copies the data payload into the launch intent).
        val data = intent?.let { AppPushNotifications.launchUri(BuildConfig.WEB_HOST, it) } ?: return
        if (data.scheme == BuildConfig.URL_SCHEME && data.host == "auth" && data.path == "/callback") {
            redirects.trySend(data.toString())
            return
        }
        links.trySend(data.toString())
    }

    /** Opens [url] in a Custom Tab (shares the browser's session). False when unsafe or no browser. */
    private fun openInCustomTab(url: String): Boolean {
        if (!SafeInput.isSafeBrowserUrl(url)) {
            AunLog.w("auth", "refused unsafe custom tab url")
            return false
        }
        return try {
            val tab = customTab((application as StudioApplication).container.displayPrefs.themeNow())
            tab.intent.putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://$packageName"))
            tab.launchUrl(this, Uri.parse(url))
            true
        } catch (e: ActivityNotFoundException) {
            AunLog.w("auth", "no browser", "type" to e.javaClass.simpleName)
            false
        }
    }
}

/** A browser tab whose bar is light or dark as the app is, whatever the phone's setting. */
internal fun customTab(mode: ThemeMode?): CustomTabsIntent = CustomTabsIntent.Builder().setShowTitle(true).setColorScheme(
    when (mode) {
        ThemeMode.DARK -> CustomTabsIntent.COLOR_SCHEME_DARK
        ThemeMode.LIGHT -> CustomTabsIntent.COLOR_SCHEME_LIGHT
        null -> CustomTabsIntent.COLOR_SCHEME_SYSTEM
    }
).build()
