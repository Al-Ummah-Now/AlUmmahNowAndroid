package net.alummahnow.design

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.design.format.exactDateTimeLabel
import net.alummahnow.design.format.joinWatchMeta
import net.alummahnow.design.format.relativeTimeLabel
import net.alummahnow.design.format.subscribersLabel
import net.alummahnow.design.format.viewsExactLabel
import net.alummahnow.design.format.viewsLabel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The watch page's meta texts read as the website's (`count-nouns.ts`, `formatTimeAgo`, `formatAbsoluteDateTime`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WatchMetaLabelsTest {
    @get:Rule val compose = createComposeRule()

    private fun render(qualifiers: String, block: @Composable () -> List<String?>): List<String?> {
        RuntimeEnvironment.setQualifiers(qualifiers)
        var out = emptyList<String?>()
        compose.setContent { out = block() }
        compose.waitForIdle()
        return out
    }

    private companion object {
        val ISOLATES = 0x2066..0x2069
    }

    private val now = Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
    private val dates = listOf(
        "2026-12-18T11:59:30Z",
        "2026-12-18T09:00:00Z",
        "2026-12-15T17:32:00Z",
        "2026-11-20T08:00:00Z",
        "2026-10-02T12:00:00Z",
        "2025-12-01T12:00:00Z"
    )

    @Test fun zeroIsAPhrase() {
        assertEquals(
            listOf("لا توجد مشاهدات", "لا يوجد مشتركون", "لا توجد مشاهدات"),
            render("ar-ldrtl") {
                listOf(viewsLabel(0), subscribersLabel(0), viewsExactLabel(0))
            }
        )
        assertEquals(listOf("No views", "No subscribers"), render("en-ldltr") { listOf(viewsLabel(0), subscribersLabel(0)) })
    }

    @Test fun subscribers() {
        assertEquals(
            listOf("مشترك واحد", "مشتركان", "٣ مشتركين", "١١ مشتركًا", "١٫٢ ألف مشترك", "ألفا مشترك"),
            render("ar-ldrtl") { listOf(1L, 2, 3, 11, 1_200, 2_000).map { subscribersLabel(it) } }
        )
        assertEquals(
            listOf("1 subscriber", "1.2K subscribers"),
            render("en-ldltr") { listOf(1L, 1_200).map { subscribersLabel(it) } }
        )
    }

    @Test fun exactViews() {
        assertEquals(listOf("٤٨٢٠٠ مشاهدة"), render("ar-ldrtl") { listOf(viewsExactLabel(48_200)) })
        assertEquals(listOf("48,200 views"), render("en-ldltr") { listOf(viewsExactLabel(48_200)) })
    }

    @Test fun relativeTimes() {
        assertEquals(
            listOf("now", "3 hours ago", "2 days ago", "4 weeks ago", "2 months ago", "1 year ago"),
            render("en-ldltr") { dates.map { relativeTimeLabel(it, now) } }
        )
        assertEquals(
            listOf("الآن", "قبل ٣ ساعات", "قبل يومين", "قبل ٤ أسابيع", "قبل شهرين", "قبل سنة واحدة"),
            render("ar-ldrtl") { dates.map { relativeTimeLabel(it, now) } }
        )
    }

    @Test fun exactDateAndSeparators() {
        val riyadh = ZoneId.of("Asia/Riyadh")
        val en = render("en-ldltr") {
            listOf(exactDateTimeLabel("2026-12-15T17:32:00Z", riyadh), joinWatchMeta(viewsLabel(48_200), relativeTimeLabel(dates[2], now)))
        }
        val shown = en.map { label -> label.orEmpty().filter { it.code !in ISOLATES } }
        assertEquals(listOf("December 15, 2026, 8:32 PM", "48.2K views \u2022 2 days ago"), shown)
        val ar = render("ar-ldrtl") { listOf(exactDateTimeLabel("2026-12-15T17:32:00Z", riyadh)) }
        assertEquals(listOf("١٥ ديسمبر ٢٠٢٦، ٨:٣٢ م"), ar)
    }
}
