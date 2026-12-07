package net.alummahnow.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import net.alummahnow.core.bridge.notifications.PushTokenSource

/**
 * This install's FCM token. Both calls wait for Firebase's task. [configured] is the app's `FIREBASE_CONFIGURED`
 * (owner-supplied `google-services.json`); without it nothing touches Firebase.
 */
class FirebasePushTokens(private val context: Context, private val configured: Boolean) : PushTokenSource {
    fun available(): Boolean = configured && FirebaseApp.getApps(context.applicationContext).isNotEmpty()

    override suspend fun token(): String? = suspendCancellableCoroutine { cont ->
        FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
            cont.resume(if (task.isSuccessful) task.result else null)
        }
    }

    override suspend fun deleteToken() = suspendCancellableCoroutine { cont ->
        FirebaseMessaging.getInstance().deleteToken().addOnCompleteListener { cont.resume(Unit) }
    }
}
