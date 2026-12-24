package net.alummahnow.admin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.push.AdminPush
import net.alummahnow.admin.push.PushState
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.PushRegistrar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Review alerts on this device: a choice made here outlives every other reason to register it again. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AdminPushTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = AdminPrefs(context)
    private val device = FakePushDevice().apply { isConfigured = true }
    private val asked = mutableListOf<String>()
    private var refusal: CoreError? = null
    private val registrar = object : PushRegistrar {
        override suspend fun register(installId: String, token: String, locale: String, appVersion: String) = answer("on $token $locale")

        override suspend fun unregister(installId: String) = answer("off")

        private fun answer(what: String) {
            refusal?.let { throw it }
            asked += what
        }
    }
    private val push = AdminPush(device, registrar, prefs)

    @Before fun setUp() {
        AunLog.enabled = false
    }

    @Test fun `on unless turned off here`() = runBlocking {
        assertEquals(PushState.ON, push.sync("ar"))
        assertEquals(PushState.OFF, push.turn(false, "ar"))
        assertEquals(listOf("on token-1 ar", "off"), asked)
        // A new token, the next start of the app or another language does not turn them on again.
        device.token = "token-2"
        assertEquals(PushState.OFF, push.sync("en"))
        assertEquals(PushState.OFF, AdminPush(device, registrar, AdminPrefs(context)).sync("en"))
        assertEquals(2, asked.size)
        assertEquals(PushState.ON, push.turn(true, "en"))
        assertEquals("on token-2 en", asked.last())
        assertEquals(PushState.ON, push.sync("en"))
    }

    @Test fun `a choice the server did not take does not count`() {
        refusal = CoreError.Http(500)
        assertThrows(CoreError.Http::class.java) { runBlocking { push.turn(false, "en") } }
        assertFalse(prefs.alertsOff)
        prefs.alertsOff = true
        assertThrows(CoreError.Http::class.java) { runBlocking { push.turn(true, "en") } }
        assertTrue(prefs.alertsOff)
    }

    @Test fun `a device the server never knew can be turned off`() = runBlocking {
        refusal = CoreError.NotFound("device")
        assertEquals(PushState.OFF, push.turn(false, "en"))
        assertTrue(prefs.alertsOff)
    }

    @Test fun `without a token there is nothing to turn on`() {
        prefs.alertsOff = true
        device.token = null
        assertThrows(CoreError.Network::class.java) { runBlocking { push.turn(true, "en") } }
        assertTrue(prefs.alertsOff)
        assertTrue(asked.isEmpty())
    }

    @Test fun `says why there are none`() = runBlocking {
        refusal = CoreError.Http(500)
        assertEquals(PushState.FAILED, push.sync("en"))
        device.isAllowed = false
        prefs.alertsOff = true
        assertEquals("only the system can let them through", PushState.BLOCKED, push.sync("en"))
        device.isConfigured = false
        assertEquals(PushState.NOT_CONFIGURED, push.sync("en"))
        push.signOut(keepToken = false)
        assertEquals("token-1", device.token)
    }

    @Test fun `signing out keeps the choice and the token another brand needs`() = runBlocking {
        prefs.alertsOff = true
        push.signOut(keepToken = true)
        assertEquals("token-1", device.token)
        push.signOut(keepToken = false)
        assertEquals(null, device.token)
        assertEquals(listOf("off", "off"), asked)
        assertTrue(prefs.alertsOff)
    }
}
