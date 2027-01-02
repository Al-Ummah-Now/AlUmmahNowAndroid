package net.alummahnow.core.bridge.ads

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class HiddenAdsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("ads", Context.MODE_PRIVATE)

    @Test fun `stays hidden after the app starts again`() {
        HiddenAds(prefs).hide("adc_1")
        assertEquals(setOf("adc_1"), HiddenAds(prefs).ids)
    }

    @Test fun `keeps the newest 200`() {
        val hidden = HiddenAds(prefs)
        repeat(HiddenAds.MOST) { hidden.hide("adc_$it") }
        // Hidden again: the newest, and not twice
        hidden.hide("adc_0")
        hidden.hide("adc_new")
        val kept = HiddenAds(prefs).ids
        assertEquals(HiddenAds.MOST, kept.size)
        assertTrue(kept.containsAll(listOf("adc_0", "adc_new", "adc_2")))
        assertFalse("adc_1" in kept)
    }

    @Test fun `something else under its name is nothing hidden`() {
        prefs.edit().putInt("hidden", 7).commit()
        assertEquals(emptySet<String>(), HiddenAds(prefs).ids)
    }
}
