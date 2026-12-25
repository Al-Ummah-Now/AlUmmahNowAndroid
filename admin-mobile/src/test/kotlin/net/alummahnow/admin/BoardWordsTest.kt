package net.alummahnow.admin

import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import java.util.Locale
import net.alummahnow.admin.board.BoardCodes
import net.alummahnow.admin.board.kindName
import net.alummahnow.admin.board.label
import net.alummahnow.admin.board.name
import net.alummahnow.admin.board.reason
import net.alummahnow.admin.board.text
import net.alummahnow.admin.board.why
import net.alummahnow.admin.board.words
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminAnswer
import net.alummahnow.core.bridge.admin.AdminCause
import net.alummahnow.core.bridge.admin.AdminDecision.Value
import net.alummahnow.core.bridge.admin.AdminRefusal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The server's codes in plain words, and never a guess about one this app does not know. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BoardWordsTest {
    private fun res(language: String): Resources {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val at = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        return context.createConfigurationContext(at).resources
    }

    private val english = res("en")
    private val arabic = res("ar")

    /** Its name in English, its name in Arabic and why, in Arabic. */
    private fun words(title: String, reason: String? = null, source: String = "queue"): List<String?> {
        val cause = AdminCause("g", null, title, reason, "web", source, emptyList(), 1, 0, 1, NOON, NOON)
        return listOf(cause.name(english), cause.name(arabic), cause.why(arabic))
    }

    @Test fun `the usual failures read in Arabic`() {
        val usual = words("Today’s caption budget is spent", "HTTP 503 from the model")
        assertEquals("Today’s caption budget is spent", usual[0])
        assertTrue(usual[1]!!.contains("نفدت ميزانية الترجمات النصية لهذا اليوم"))
        assertTrue(usual[2]!!.contains("ردّت الخدمة بخطأ."))
        val named = words("Social post to Telegram failed", source = "email")
        assertTrue(named[1]!!.contains("فشل النشر على") && named[1]!!.contains("Telegram"))
        assertTrue(named[2]!!.contains("تعذّر إرسال الرسالة."))
        assertEquals("Something new broke", words("Something new broke")[1])
    }

    @Test fun `a date in an answer names its month`() {
        val date = Value.Date(NOON)
        assertTrue(Regex("[\\u0621-\\u064A]{4,}").containsMatchIn(date.text(arabic)))
        assertTrue('/' !in date.text(arabic) && '/' !in date.text(english))
    }

    @Test fun `an unknown code is shown as it came`() {
        assertEquals("moon phase", english.reason("reports.moon_phase"))
        val job = SampleBoard(arabic = false, now = NOON).jobs().first()
        assertTrue(job.copy(reason = "moon_phase").why(english)!!.contains("moon_phase"))
        assertEquals("It took too long", job.copy(reason = "timeout").why(english))
        assertTrue(job.kindName(arabic).isNotBlank())
    }

    @Test fun `every reason the server refuses with has its words`() {
        for (code in AdminRefusal.KNOWN + listOf("offline", "unconfirmed", "forbidden", "failed", "gone", "signIn")) {
            assertNotNull(code, BoardCodes.REFUSED.name(code))
        }
    }

    @Test fun `every answer and action has its words in both languages`() {
        val names =
            AdminAnswer.entries.map { it.label } +
                AdminAccountAction.entries.flatMap { listOf(it.words.name, it.words.about, it.words.done) }
        for (name in names) assertTrue(english.getString(name) != arabic.getString(name))
        for (reason in listOf("inappropriate", "spam", "harassment", "copyright", "misinformation", "other")) {
            assertNotNull(reason, BoardCodes.WHY.name("reports.$reason"))
        }
    }

    @Test fun `every item of the sample has a name, whatever the server knows of it`() {
        for (item in SampleBoard(arabic = true, now = NOON).decisions()) {
            assertTrue(item.copy(title = "").name(arabic).isNotBlank())
            assertTrue(item.copy(isWithheld = true).name(arabic).isNotBlank())
        }
    }
}
