package net.alummahnow.tv

import android.app.Activity
import android.os.Looper
import android.widget.TextView
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayerTimeTextTest {
    private val ar = Locale.forLanguageTag("ar")

    @Test fun rendersMedia3TimeInArabicDigits() {
        assertEquals("٠:٠٠", PlayerTimeText.render("00:00", ar))
        assertEquals("٤٥:١٠", PlayerTimeText.render("45:10", ar))
        assertEquals("١:٠٢:٠٥", PlayerTimeText.render("1:02:05", ar))
        assertEquals("١٢٣:٠٠:٠٠", PlayerTimeText.render("123:00:00", ar))
        assertEquals("-٠:٣٠", PlayerTimeText.render("-00:30", ar))
    }

    @Test fun englishKeepsLatinDigitsInTheAppClockShape() {
        assertEquals("0:00", PlayerTimeText.render("00:00", Locale.ENGLISH))
        assertEquals("5:00", PlayerTimeText.render("05:00", Locale.ENGLISH))
        assertEquals("1:02:05", PlayerTimeText.render("1:02:05", Locale.ENGLISH))
        // A device formatter that already wrote ٠–٩ still ends up in the UI language's digits.
        assertEquals("45:10", PlayerTimeText.render("٤٥:١٠", Locale.ENGLISH))
    }

    @Test fun unexpectedTextOnlyHasItsDigitsChanged() {
        assertEquals("--:٠٠", PlayerTimeText.render("--:00", ar))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test fun tvPlayerControlsShowArabicDigitsAndNoDotSeparator() {
        RuntimeEnvironment.setQualifiers("ar-ldrtl-w960dp-h540dp-land-television-xhdpi")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = tvPlayerView(activity, FixedPlayer(positionMs = 300_000, durationMs = 2_710_000), ar)
        // The controls fill in the time once they are attached to a window.
        activity.setContentView(view)
        view.showController()
        shadowOf(Looper.getMainLooper()).idle()
        val position = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_position)
        val duration = view.findViewById<TextView>(androidx.media3.ui.R.id.exo_duration)
        assertEquals("position", "٥:٠٠", shown(position))
        assertEquals("duration", "٤٥:١٠", shown(duration))
        val row = position.parent as android.view.ViewGroup
        val texts = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().map(::shown)
        assertEquals(listOf("٥:٠٠", "/", "٤٥:١٠"), texts)
    }

    private fun shown(view: TextView): String =
        (view.transformationMethod?.getTransformation(view.text, view) ?: view.text).toString()
}
