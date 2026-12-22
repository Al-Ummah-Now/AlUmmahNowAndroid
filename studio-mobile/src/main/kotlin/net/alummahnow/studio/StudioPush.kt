package net.alummahnow.studio

import android.content.Context
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.notifications.AppPushRegistrar
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.push.AppPushNotifications
import org.json.JSONObject

/** `PUT` / `DELETE /api/devices/:installId` as the active account, through aun-core (token refresh on 401). */
internal class CorePushRegistrar(private val call: suspend (PathCall) -> Unit) : AppPushRegistrar {
    override suspend fun register(app: String, installId: String, token: String, locale: String, appVersion: String) {
        val payload = JSONObject()
            .put("app", app)
            .put("provider", "fcm")
            .put("platform", "android")
            .put("token", token)
            .put("locale", locale)
            .put("appVersion", appVersion.take(MAX_VERSION_LEN))
            .toString()
        withContext(Dispatchers.IO) { call(path("PUT", installId, payload)) }
    }

    override suspend fun unregister(installId: String) {
        withContext(Dispatchers.IO) { call(path("DELETE", installId, null)) }
    }

    private fun path(method: String, installId: String, body: String?) = PathCall(
        method = method,
        pathTemplate = "/api/devices/{installId}",
        pathParams = mapOf("installId" to installId),
        query = emptyMap(),
        headers = emptyMap(),
        bodyJson = body,
        idempotencyKey = UUID.randomUUID().toString(),
        authRequired = true
    )

    private companion object {
        const val MAX_VERSION_LEN = 32
    }
}

/** FCM entry point: refreshes the registration on a new token and shows pushes that arrive in the foreground. */
class StudioMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Notifications speak the app's language, also those FCM draws itself while the app is in the background. */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onNewToken(token: String) {
        val container = (application as StudioApplication).container
        val push = container.push ?: return
        if (container.session.active.value == null) return
        scope.launch { push.register(container.pushLocale()) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        AppPushNotifications.show(this, message.data, MainActivity::class.java, BuildConfig.WEB_HOST, message.notification?.channelId)
    }
}
