package net.alummahnow.admin.push

import android.content.Context
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.alummahnow.admin.AdminApplication
import net.alummahnow.admin.AdminLocale

/** FCM entry point. The token and the message contents are never logged. */
class AdminMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AdminLocale.wrap(newBase))

    override fun onNewToken(token: String) {
        // Every brand signed in on this device sends to the one token.
        val app = application as AdminApplication
        app.brands.all.map(app::containerOf).filter { it.session.active.value != null }.forEach { brand ->
            val language = AdminLocale.locale(this, brand.prefs).language
            scope.launch { AdminPush.register(applicationContext, brand.push, brand.prefs.installId, language) }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        AdminNotifications.handle(
            this,
            message.data,
            (application as AdminApplication).brands,
            message.notification?.title,
            message.notification?.body
        )
    }
}
