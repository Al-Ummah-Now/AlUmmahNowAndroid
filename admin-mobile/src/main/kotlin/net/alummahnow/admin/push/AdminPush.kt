package net.alummahnow.admin.push

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import net.alummahnow.admin.AdminPrefs
import net.alummahnow.admin.BuildConfig
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.PushRegistrar

/** What Settings says about alerts on this device; [OFF] is someone's own choice. */
enum class PushState { ON, OFF, NOT_CONFIGURED, BLOCKED, FAILED }

/** What this device can do about pushes. */
interface PushDevice {
    val isConfigured: Boolean

    /** The system lets this app's notifications through; only its own settings change that. */
    val isAllowed: Boolean

    suspend fun token(): String?

    suspend fun dropToken()
}

/**
 * Firebase Cloud Messaging. Without the owner's Firebase config (`google-services.json`) the build has no Firebase app: push is
 * off and Settings says so.
 */
class FirebaseDevice(private val context: Context) : PushDevice {
    override val isConfigured get() = BuildConfig.FIREBASE_CONFIGURED && FirebaseApp.getApps(context).isNotEmpty()
    override val isAllowed get() = NotificationManagerCompat.from(context).areNotificationsEnabled()

    override suspend fun token(): String? = suspendCancellableCoroutine { cont ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            cont.resume(if (task.isSuccessful) task.result else null)
        }
    }

    override suspend fun dropToken() {
        runCatching { FirebaseMessaging.getInstance().deleteToken() }
    }
}

/**
 * Review alerts on this device, for one brand: its entry in the push registry (`PUT /api/v1/devices/:installId`, `app: "admin"`,
 * `provider: "fcm"`), unless someone turned them off here. Tests never reach FCM: they use fakes of [PushDevice] and [PushRegistrar].
 */
class AdminPush(private val device: PushDevice, private val registrar: PushRegistrar, private val prefs: AdminPrefs) {
    /** Registers this device if its alerts are on, and says how they stand. The system's settings may have changed since. */
    suspend fun sync(language: String): PushState = when {
        !device.isConfigured -> PushState.NOT_CONFIGURED
        !device.isAllowed -> PushState.BLOCKED
        prefs.alertsOff -> PushState.OFF
        else -> try {
            register(language)
            PushState.ON
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            AunLog.e("push", "register failed", e)
            PushState.FAILED
        }
    }

    /** Turns the alerts on this device on or off. What was chosen counts once the server has it; until then this throws. */
    suspend fun turn(on: Boolean, language: String): PushState {
        if (on) register(language) else unregister()
        prefs.alertsOff = !on
        return if (on) PushState.ON else PushState.OFF
    }

    /** Signing out takes this install out of the registry and drops the FCM token, unless another brand needs it ([keepToken]). */
    suspend fun signOut(keepToken: Boolean) {
        if (!device.isConfigured) return
        runCatching { registrar.unregister(prefs.installId) }.onFailure { AunLog.e("push", "unregister failed", it) }
        if (!keepToken) device.dropToken()
    }

    /** A device the server does not know gets no alerts, which is what was asked for. */
    @Suppress("SwallowedException")
    private suspend fun unregister() = try {
        registrar.unregister(prefs.installId)
    } catch (_: CoreError.NotFound) {
    }

    private suspend fun register(language: String) {
        val token = device.token() ?: throw CoreError.Network(IOException("no push token"))
        registrar.register(prefs.installId, token, language, BuildConfig.VERSION_NAME)
    }
}
