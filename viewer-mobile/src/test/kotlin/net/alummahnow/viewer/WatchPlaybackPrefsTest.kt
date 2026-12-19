package net.alummahnow.viewer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.viewer.SavedProgress
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.watch.SavedPosition
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WatchPlaybackPrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    @Test fun `a guest's positions stay on the device, newest 50, for 90 days`() {
        var now = 1_000_000_000_000L
        val store = DeviceWatchProgress(prefs("progress-test")) { now }
        store.save("v1", 300.0, 2_700.0)
        assertEquals(SavedPosition(300.0, 2_700.0, completed = false), store.load("v1"))
        store.save("v1", 2_600.0, 2_700.0)
        assertTrue("past 90% it counts as watched", store.load("v1")!!.completed)

        repeat(50) {
            now += 1
            store.save("extra-$it", 20.0, 100.0)
        }
        assertNull("the oldest of 51 is dropped", store.load("v1"))
        assertEquals(20.0, store.load("extra-49")!!.positionSeconds, 0.0)

        now += 91L * 24 * 60 * 60 * 1000
        assertNull("older than 90 days", store.load("extra-49"))
    }

    @Test fun `the account's saved position wins when signed in`() = runTest {
        val device = DeviceWatchProgress(prefs("progress-test-2")).apply { save("v1", 50.0, 600.0) }
        val account: ViewerRepository = object : ViewerRepository by FakeViewerRepository() {
            override suspend fun savedProgress(videoId: String) = SavedProgress(120.0, 600.0, false)
        }
        assertEquals(120.0, savedPositions(account, signedIn = true, device).of("v1")!!.positionSeconds, 0.0)
        assertEquals(50.0, savedPositions(account, signedIn = false, device).of("v1")!!.positionSeconds, 0.0)
        assertNull(savedPositions(null, signedIn = false, device = null).of("v1"))
    }

    @Test fun `Autoplay is on by default and follows the account once signed in`() {
        val scope = TestScope(UnconfinedTestDispatcher())
        val saved = mutableListOf<Boolean>()
        val account: ViewerRepository = object : ViewerRepository by FakeViewerRepository() {
            override suspend fun autoplayNext() = false
            override suspend fun setAutoplayNext(on: Boolean) {
                saved += on
            }
        }
        val pref = AutoplayPreference(prefs("autoplay-test"), scope)
        assertTrue(pref.on.value)
        pref.set(false)
        assertFalse(pref.on.value)
        assertTrue("a guest's switch stays on the device", saved.isEmpty())
        pref.set(true)
        pref.attach(account)
        assertFalse("the account's switch replaces the device's", pref.on.value)
        pref.set(true)
        assertEquals(listOf(true), saved)
    }
}
