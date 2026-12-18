package net.alummahnow.tv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.File
import net.alummahnow.core.bridge.AunClient
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.catalog.TemporaryCatalogRepository
import net.alummahnow.core.bridge.live.HttpLiveRepository
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryConsent
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.viewer.R as ViewerR
import net.alummahnow.feature.viewer.explore.ExploreScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialEnabled = prefs.getBoolean(KEY_TELEMETRY, false)
        val telemetry = CoreTelemetryService.createOrNull(
            appVersion = BuildConfig.VERSION_NAME,
            deviceClass = "tv",
            videosApiBaseUrl = BuildConfig.API_BASE_URL,
            userAgent = "AlUmmahNow-TV-Android/${BuildConfig.VERSION_NAME}",
            clientHeader = AunClient.value("tv", BuildConfig.VERSION_NAME),
            bufferPath = File(applicationContext.noBackupFilesDir, "tv-telemetry-buffer.json").absolutePath,
            initialEnabled = initialEnabled
        )
        CoreTelemetryService.installUncaughtExceptionHandler(telemetry)
        setContent {
            var telemetryEnabled by rememberSaveable { mutableStateOf(initialEnabled) }
            LaunchedEffect(telemetryEnabled) {
                if (telemetryEnabled) telemetry.flush()
            }
            DisposableEffect(Unit) {
                onDispose { telemetry.persist() }
            }
            TvApp(
                telemetryEnabled = telemetryEnabled,
                catalog = remember { TemporaryCatalogRepository(BuildConfig.API_BASE_URL) },
                live = remember { HttpLiveRepository(BuildConfig.API_BASE_URL) },
                onToggleTelemetry = {
                    val next = !telemetryEnabled
                    if (next) {
                        if (telemetry.setConsent(TelemetryConsent.FULL) && prefs.edit().putBoolean(KEY_TELEMETRY, true).commit()) {
                            telemetryEnabled = true
                        } else {
                            telemetry.setConsent(TelemetryConsent.OFF)
                            prefs.edit().putBoolean(KEY_TELEMETRY, false).commit()
                            telemetryEnabled = false
                        }
                    } else {
                        telemetry.setConsent(TelemetryConsent.OFF)
                        if (prefs.edit().putBoolean(KEY_TELEMETRY, false).commit()) {
                            telemetryEnabled = false
                        }
                    }
                }
            )
        }
    }

    companion object {
        private const val PREFS_NAME = "aun_tv_prefs"
        private const val KEY_TELEMETRY = "telemetry_enabled"
    }
}

/** The TV app's root screen, also used by the store screenshot tests. */
@Composable
fun TvApp(
    mode: ThemeMode? = null,
    telemetryEnabled: Boolean = false,
    onToggleTelemetry: (() -> Unit)? = null,
    catalog: CatalogRepository? = null,
    live: LiveRepository? = null
) {
    var screen by rememberSaveable { mutableStateOf(TvScreen.Home) }
    var videoId by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var parentScreen by rememberSaveable { mutableStateOf(TvScreen.Search) }
    var searchParent by rememberSaveable { mutableStateOf(TvScreen.Home) }
    BackHandler(screen != TvScreen.Home) {
        screen = when (screen) {
            TvScreen.Support -> TvScreen.Settings
            TvScreen.Video -> parentScreen
            TvScreen.Search -> searchParent
            else -> TvScreen.Home
        }
    }
    AunTheme(mode = mode) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.safeDrawingPadding().padding(horizontal = 48.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                when (screen) {
                    TvScreen.Home -> {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                        if (catalog != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction(stringResource(R.string.tv_search), initialFocus = true) {
                                    category = null
                                    searchParent = TvScreen.Home
                                    screen = TvScreen.Search
                                }
                                TvAction(stringResource(ViewerR.string.explore_title)) { screen = TvScreen.Explore }
                                TvAction(stringResource(R.string.settings)) { screen = TvScreen.Settings }
                            }
                            if (live != null) {
                                TvHomeFeed(catalog, Modifier.weight(1f)) {
                                    videoId = it
                                    parentScreen = TvScreen.Home
                                    screen = TvScreen.Video
                                }
                            }
                        } else {
                            TvAction(stringResource(R.string.settings), initialFocus = true) { screen = TvScreen.Settings }
                        }
                    }
                    TvScreen.Settings -> {
                        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineLarge)
                        TvAction(stringResource(R.string.support_links), initialFocus = true) { screen = TvScreen.Support }
                        if (onToggleTelemetry != null) {
                            val stateText = stringResource(
                                if (telemetryEnabled) DesignR.string.aun_diagnostics_on else DesignR.string.aun_diagnostics_off
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvAction("${stringResource(DesignR.string.aun_diagnostics_toggle)}: $stateText") {
                                    onToggleTelemetry()
                                }
                                Text(
                                    text = stringResource(DesignR.string.aun_diagnostics_description),
                                    modifier = Modifier.widthIn(max = 640.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }
                    TvScreen.Support -> TvSupportLinks()
                    TvScreen.Search -> if (catalog != null) {
                        TvSearch(
                            repository = catalog,
                            category = category,
                            onBack = { screen = searchParent },
                            onVideo = { id ->
                                videoId = id
                                parentScreen = TvScreen.Search
                                screen = TvScreen.Video
                            }
                        )
                    }
                    TvScreen.Explore -> if (catalog != null) {
                        val openSite = rememberTvSiteOpener()
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvAction(stringResource(ViewerR.string.explore_title), initialFocus = true) { screen = TvScreen.Home }
                            TvAction(stringResource(R.string.tv_search)) {
                                category = null
                                searchParent = TvScreen.Explore
                                screen = TvScreen.Search
                            }
                        }
                        ExploreScreen(
                            catalog,
                            live,
                            onCategory = {
                                category = it
                                searchParent = TvScreen.Explore
                                screen = TvScreen.Search
                            },
                            onVideo = {
                                videoId = it
                                parentScreen = TvScreen.Explore
                                screen = TvScreen.Video
                            },
                            onChannel = { openSite("channels", it) },
                            onLive = { openSite("live", it) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TvScreen.Video -> if (catalog != null) {
                        videoId?.let { TvSearchPlayback(catalog, it) }
                    }
                }
            }
        }
    }
}

private enum class TvScreen { Home, Settings, Support, Search, Explore, Video }
