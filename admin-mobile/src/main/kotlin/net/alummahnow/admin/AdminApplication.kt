package net.alummahnow.admin

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import net.alummahnow.admin.media.PrivateMedia
import net.alummahnow.admin.push.AdminNotifications
import net.alummahnow.admin.security.SecureWindows
import net.alummahnow.admin.widgets.AdminWidgets
import net.alummahnow.admin.widgets.AdminWidgetsHost
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.telemetry.CoreTelemetryService

class AdminApplication :
    Application(),
    SingletonImageLoader.Factory,
    AdminWidgetsHost {
    val brands: AdminBrands by lazy { AdminBrands(this) }

    /** One per brand, created on first use, so tests that only need the process (and no Rust core) never load it. */
    private val containers = mutableMapOf<String, AdminContainer>()

    /** The open brand's services. */
    val container: AdminContainer get() = containerOf(brands.open)

    /** The open brand's services, for the widgets: they follow the app to another brand. */
    private val open by lazy { MutableStateFlow<AdminServices>(container) }

    private val startedWidgets by lazy {
        AdminWidgets(
            this,
            open,
            BuildConfig.VERSION_NAME,
            MainActivity::class.java,
            CoroutineScope(SupervisorJob() + Dispatchers.Default)
        ).also { it.start() }
    }

    /** Started by the first screen, widget or update that needs them. Their figures are the pages', which production does not have yet. */
    override val adminWidgets: AdminWidgets? get() = if (AdminContainer.WHOLE) startedWidgets else null

    fun containerOf(brand: AdminBrand): AdminContainer = synchronized(containers) {
        // A crash is reported to the brand that is open.
        if (containers.isEmpty()) CoreTelemetryService.installUncaughtExceptionHandler { container.telemetry }
        containers.getOrPut(brand.id) {
            AdminContainer(this, brand, othersSignedIn = { brands.all.any { it.id != brand.id && isSignedIn(it) } })
        }
    }

    private fun isSignedIn(brand: AdminBrand): Boolean = containerOf(brand).session.active.value != null

    /** Opens another brand: the one being left is locked, so coming back asks for the device unlock again. */
    fun openBrand(id: String): Boolean {
        val leaving = brands.open
        if (!brands.select(id)) return false
        if (leaving.id != id) containerOf(leaving).lock.lockNow()
        if (AdminContainer.WHOLE) open.value = container
        return true
    }

    override fun onCreate() {
        super.onCreate()
        AunLog.enabled = BuildConfig.DEBUG
        registerActivityLifecycleCallbacks(SecureWindows)
        AdminNotifications.ensureChannels(AdminLocale.wrap(this))
    }

    /** Any image a shared component loads: memory only (no disk cache), over the private client. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = PrivateMedia.imageLoader(context)
}
