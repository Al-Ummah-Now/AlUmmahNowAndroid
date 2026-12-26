package net.alummahnow.admin

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.alummahnow.admin.push.AdminNotifications
import net.alummahnow.admin.security.DeviceAuth
import net.alummahnow.admin.security.SecureWindows
import net.alummahnow.admin.ui.AdminApp
import net.alummahnow.admin.ui.OpenTarget
import net.alummahnow.admin.widgets.AdminWidgets
import net.alummahnow.admin.widgets.adminWidgets
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.SafeInput
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.design.theme.customTab
import net.alummahnow.design.theme.enableThemedEdgeToEdge

class MainActivity : ComponentActivity() {
    /** OAuth redirects (`<scheme>://auth/callback?...`), delivered once each. */
    private val redirects = Channel<String>(Channel.BUFFERED)

    /** An item to open from a notification (after the device unlock). */
    private val openTargets = MutableStateFlow<OpenTarget?>(null)

    /** Screenshot attempts (Android 14+). FLAG_SECURE makes them black; the app re-blurs and audits. */
    private val captures = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private var captureCallback: Any? = null

    private val app get() = application as AdminApplication

    /** One brand for the life of the activity: opening another starts over ([openBrand]). */
    private val container by lazy { app.container }

    private val confirmCredential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) container.lock.unlocked()
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AdminLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        SecureWindows.secure(window)
        super.onCreate(savedInstanceState)
        enableThemedEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        val widgets = adminWidgets
        if (widgets != null) lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { widgets.whileOpen() } }
        setContent {
            AdminApp(
                services = container,
                redirects = redirects.receiveAsFlow(),
                openTargets = openTargets,
                captures = captures,
                deviceSecure = { DeviceAuth.isDeviceSecure(this) },
                openInBrowser = ::openInCustomTab,
                requestUnlock = ::requestUnlock,
                onLanguageChanged = ::recreate,
                widgets = widgets
            )
        }
    }

    override fun onStart() {
        super.onStart()
        container.lock.onForeground()
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            captureCallback = CaptureWatch.start(this) { captures.tryEmit(Unit) }
        }
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) CaptureWatch.stop(this, captureCallback)
        captureCallback = null
        container.lock.onBackground()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        val data = intent.data
        if (isAuthCallback(data)) {
            redirects.trySend(data.toString())
            return
        }
        AdminWidgets.tapOf(data)?.let {
            openTargets.value = OpenTarget.Page(it)
            return
        }
        val target = intent.getStringExtra(AdminNotifications.EXTRA_REVIEW_ID)?.takeIf(SafeInput::isSafeId)
            ?.let { OpenTarget.Review(it, claim = intent.getBooleanExtra(AdminNotifications.EXTRA_CLAIM, false)) }
            ?: AdminNotifications.pageOf(intent::getStringExtra)
            ?: return
        // An alert of another brand opens that brand first. One the system showed carries the message's own data.
        val brand = intent.getStringExtra(AdminNotifications.EXTRA_BRAND)
            ?: intent.getStringExtra(AdminNotifications.DATA_TENANT)
            ?: AdminBrand.DEFAULT_ID
        if (brand != container.brandId) openBrand(brand, intent.extras) else openTargets.value = target
    }

    /**
     * Opens another brand in a new task, so no screen, open item or saved state of the one being left is carried over.
     * The brand chooser (its design is not approved yet, docs/BRANDS.md) and alerts of another brand call this.
     */
    internal fun openBrand(id: String, extras: Bundle? = null) {
        if (!app.openBrand(id)) {
            AunLog.w("brand", "unknown brand")
            return
        }
        val start = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extras?.let(start::putExtras)
        startActivity(start)
    }

    private fun isAuthCallback(data: Uri?): Boolean {
        if (data == null) return false
        return data.scheme == AdminContainer.SCHEME && data.host == "auth" && data.path == "/callback"
    }

    private fun requestUnlock() {
        val launch = DeviceAuth.authenticate(
            this,
            getString(R.string.lock_prompt_title),
            getString(R.string.lock_prompt_subtitle)
        ) { ok -> if (ok) container.lock.unlocked() }
        if (launch != null) confirmCredential.launch(launch)
    }

    /** Opens [url] in a Custom Tab (the browser's session). False when there is no browser. */
    private fun openInCustomTab(url: String): Boolean {
        if (!SafeInput.isSafeBrowserUrl(url)) {
            AunLog.w("auth", "refused unsafe custom tab url")
            return false
        }
        return try {
            val tab = customTab(container.prefs.dark?.let { if (it) ThemeMode.DARK else ThemeMode.LIGHT })
            tab.intent.putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://$packageName"))
            tab.launchUrl(this, Uri.parse(url))
            true
        } catch (e: ActivityNotFoundException) {
            AunLog.w("auth", "no browser", "type" to e.javaClass.simpleName)
            false
        }
    }
}

/** Android 14+ screenshot detection, kept apart so older devices never load the API 34 types. */
@androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private object CaptureWatch {
    fun start(activity: android.app.Activity, onCapture: () -> Unit): Any {
        val callback = android.app.Activity.ScreenCaptureCallback { onCapture() }
        activity.registerScreenCaptureCallback(activity.mainExecutor, callback)
        return callback
    }

    fun stop(activity: android.app.Activity, callback: Any?) {
        (callback as? android.app.Activity.ScreenCaptureCallback)?.let { activity.unregisterScreenCaptureCallback(it) }
    }
}
