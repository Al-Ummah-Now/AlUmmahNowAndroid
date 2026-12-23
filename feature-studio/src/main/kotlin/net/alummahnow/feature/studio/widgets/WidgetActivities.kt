package net.alummahnow.feature.studio.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.studio.widgets.WidgetRound
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.rememberSiteTheme
import net.alummahnow.feature.studio.R

/** "Home screen widgets" in Studio: adds widgets, and has the one setting they share. */
class StudioWidgetsActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgets = studioWidgets ?: return finish()
        enableEdgeToEdge()
        val choice = intent.widgetChoice()
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { widgets.whileOpen() } }
        setContent {
            AunTheme(site = rememberSiteTheme(widgets.siteTheme)) {
                val pace by widgets.settings.pace.collectAsStateWithLifecycle()
                var placed by remember { mutableStateOf(emptyMap<WidgetKind, Int>()) }
                // The launcher's own dialog is over this page while it adds one.
                LifecycleResumeEffect(Unit) {
                    placed = widgets.widgets().groupingBy { it.kind }.eachCount()
                    onPauseOrDispose { }
                }
                WidgetsScreen(
                    pace = pace,
                    placed = placed,
                    sample = { kind, size -> widgets.sample(kind, size) },
                    actions = WidgetsPageActions(
                        onBack = ::finish,
                        onAdd = if (widgets.canAdd) ({ if (!widgets.add(it, choice)) sayHow() }) else null,
                        onPace = widgets::setPace,
                        onRefresh = { lifecycleScope.launch { widgets.refreshNow() } }
                    )
                )
            }
        }
    }

    private fun sayHow() = Toast.makeText(this, R.string.studio_widget_add_by_hand, Toast.LENGTH_LONG).show()

    companion object {
        /** [choice]: what a widget added from here starts with. */
        fun intent(context: Context, choice: WidgetChoice = WidgetChoice()): Intent =
            Intent(context, StudioWidgetsActivity::class.java).put(choice)
    }
}

/**
 * A widget's own settings. The launcher opens it (so it is open to other apps) with a widget's id: any other id closes it,
 * and it hands nothing back but that id.
 */
class StudioWidgetConfigActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val widgets = studioWidgets ?: return finish()
        val kind = widgets.kindOf(id) ?: return finish()
        enableEdgeToEdge()
        setContent {
            AunTheme(site = rememberSiteTheme(widgets.siteTheme)) {
                val snapshot by widgets.snapshot.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { widgets.refresh(WidgetRound.OPENED) }
                WidgetConfigScreen(
                    kind = kind,
                    chosen = remember { widgets.settings.choice(id) },
                    snapshot = snapshot,
                    actions = WidgetConfigActions(
                        onBack = ::finish,
                        onUpdates = { startActivity(StudioWidgetsActivity.intent(this)) },
                        onOpenStudio = { widgets.openStudio(this) },
                        onSave = { choice ->
                            widgets.launch(onDone = {}) { widgets.choose(id, choice) }
                            setResult(RESULT_OK, result)
                            finish()
                        }
                    )
                )
            }
        }
    }

    companion object {
        fun intent(context: Context, id: Int): Intent =
            Intent(context, StudioWidgetConfigActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    }
}
