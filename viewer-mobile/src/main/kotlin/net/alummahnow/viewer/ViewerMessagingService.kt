package net.alummahnow.viewer

import android.content.Context
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.design.language.AppLanguage
import net.alummahnow.push.AppPushNotifications

/** FCM entry point: refreshes the registration on a new token and shows pushes that arrive in the foreground. */
class ViewerMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Notifications speak the app's language, also those FCM draws itself while the app is in the background. */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onNewToken(token: String) {
        val container = (application as AunViewerApp).container
        val push = container.pushRegistration ?: return
        if (container.authState.value !is AuthState.SignedIn) return
        scope.launch { push.register(container.pushLocale()) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        AppPushNotifications.show(this, message.data, MainActivity::class.java, BuildConfig.WEB_HOST, message.notification?.channelId)
    }
}
