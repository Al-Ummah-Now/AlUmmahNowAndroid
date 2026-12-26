package net.alummahnow.admin.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import net.alummahnow.admin.AdminLocale
import net.alummahnow.admin.security.SecureWindows
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.enableThemedEdgeToEdge
import net.alummahnow.design.theme.rememberSiteTheme

/**
 * A widget's own settings. The launcher opens it (so it is open to other apps) with a widget's id: any other id closes it, it shows no
 * figure, and it hands nothing back but that id.
 */
class AdminWidgetConfigActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AdminLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        SecureWindows.secure(window)
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val widgets = adminWidgets ?: return finish()
        val kind = widgets.kindOf(id) ?: return finish()
        enableThemedEdgeToEdge()
        setContent {
            AunTheme(site = rememberSiteTheme(widgets.siteTheme)) {
                AdminWidgetConfigScreen(
                    kind,
                    chosen = remember { widgets.settings.choice(id) },
                    onBack = ::finish,
                    onSave = { choice ->
                        widgets.launch(onDone = {}) { widgets.choose(id, choice) }
                        setResult(RESULT_OK, result)
                        finish()
                    }
                )
            }
        }
    }
}
