package net.alummahnow.core.bridge.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The re-upload matcher, on the same cases as Desktop's ReuploadFileSearchTests (AlUmmahNowDesktop#200), so a file is
 * judged the same on every platform; then the after-pick check mobile adds.
 */
class ReuploadMatcherTest {
    private fun video(
        title: String,
        original: String? = null,
        size: Long? = null,
        localized: Map<String, String> = emptyMap()
    ) = StudioVideo(
        id = "v1",
        title = title,
        titleLocalized = localized,
        status = ContentStatus.FAILED,
        failureKind = "upload",
        failureRecovery = "upload_again",
        originalFilename = original,
        fileSize = size
    )

    private fun f(path: String, size: Long = 100) = path to size

    private fun names(hits: List<ReuploadFileHit>) = hits.map { ReuploadMatcher.fileNameOf(it.path) }

    // ---- What to look for ----

    @Test fun startsWithTheOriginalFileNameElseTheTitle() {
        assertEquals("seerah-ep11 final", ReuploadMatcher.lookFor(video("Seerah 11", " seerah-ep11 final.MP4 "), "en"))
        assertEquals("Seerah 11", ReuploadMatcher.lookFor(video("Seerah 11"), "en"))
        assertEquals("Seerah 11", ReuploadMatcher.lookFor(video("Seerah 11", "   "), "en"))
        // The title in the app's language
        val both = video("Seerah 11", localized = mapOf("en" to "Seerah 11", "ar" to "السيرة ١١"))
        assertEquals("السيرة ١١", ReuploadMatcher.lookFor(both, "ar"))
    }

    // ---- Arabic as people write it ----

    @Test fun foldsTheLettersWrittenEitherWay() {
        listOf(
            "إيمان" to "ايمان",
            "آيات القرآن" to "ايات القران",
            "خطبة الجمعة" to "خطبه الجمعه",
            "فتاوى" to "فتاوي",
            "مسؤول" to "مسوول",
            "ٱلرَّحْمَٰن" to "الرحمن",
            "الحلقة ١٢" to "الحلقه 12",
            "Part_۳" to "part 3"
        ).forEach { (text, expected) -> assertEquals(text, expected, ReuploadMatcher.key(text)) }
    }

    @Test fun findsArabicNamesWrittenAnotherWay() {
        val files = listOf(f("/v/خطبه الجمعه الحلقه 3.mp4"), f("/v/other.mp4"))
        val hits = ReuploadMatcher.rank(files, video("x"), "خُطْبَة الجُمُعَة الحلقة ٣")
        assertEquals(listOf("خطبه الجمعه الحلقه 3.mp4"), names(hits))
    }

    // ---- Ranking ----

    @Test fun theSameFileNameComesFirstThenTheTitleThenTheMostWords() {
        val v = video("Seerah the Makkan years episode 11", original = "seerah-ep11.mp4")
        val files = listOf(
            f("/v/seerah episode 2.mp4"),
            f("/v/Seerah the Makkan years episode 11.mov"),
            f("/v/seerah_ep11.mp4"),
            f("/v/seerah the makkan years.mp4"),
            f("/v/holiday.mp4")
        )
        val hits = ReuploadMatcher.rank(files, v, "seerah episode 11")
        // One searched word of three is too few: "seerah the makkan years" and "holiday" are left out
        assertEquals(listOf("seerah_ep11.mp4", "Seerah the Makkan years episode 11.mov", "seerah episode 2.mp4"), names(hits))
        assertEquals(ReuploadMatchReason.FILENAME, hits[0].reason)
        assertEquals(ReuploadMatchReason.TITLE, hits[1].reason)
        assertNull(hits[2].reason)
    }

    @Test fun theSizeTheServerKeptRaisesAFileAndKeepsItListed() {
        val v = video("Friday khutbah", size = 5000)
        val files = listOf(f("/v/khutbah a.mp4", 10), f("/v/VID_0042.mp4", 5000), f("/v/khutbah b.mp4", 20))
        val hits = ReuploadMatcher.rank(files, v, "khutbah")
        assertEquals("VID_0042.mp4", names(hits)[0])
        assertEquals(ReuploadMatchReason.SIZE, hits[0].reason)
        assertEquals(3, hits.size)
    }

    @Test fun nameAndSizeTogetherIsTheStrongest() {
        val v = video("Friday khutbah", original = "khutbah.mp4", size = 5000)
        val hits = ReuploadMatcher.rank(listOf(f("/v/other.mp4", 5000), f("/v/khutbah.mp4", 5000)), v, "")
        assertEquals("khutbah.mp4", names(hits)[0])
        assertEquals(ReuploadMatchReason.NAME_AND_SIZE, hits[0].reason)
    }

    @Test fun anEmptySearchListsEveryFileInNaturalOrder() {
        val hits = ReuploadMatcher.rank(listOf(f("/v/part 10.mp4"), f("/v/part 2.mp4"), f("/v/part 1.mp4")), video("x"), "  ")
        assertEquals(listOf("part 1.mp4", "part 2.mp4", "part 10.mp4"), names(hits))
    }

    @Test fun leavesOutFilesWithTooFewOfTheWords() {
        assertEquals(listOf("kahf.mp4"), names(ReuploadMatcher.rank(listOf(f("/v/kahf.mp4"), f("/v/seerah.mp4")), video("x"), "Kahf")))
        assertTrue(ReuploadMatcher.rank(listOf(f("/v/kahf.mp4")), video("x"), "nothing like it").isEmpty())
    }

    @Test fun aFolderNameCountsForLess() {
        val hits = ReuploadMatcher.rank(listOf(f("/v/kahf/part 1.mp4"), f("/v/kahf part 1.mp4")), video("x"), "kahf part 1", "/v")
        assertEquals(listOf("kahf part 1.mp4", "part 1.mp4"), names(hits))
        assertEquals("", hits[0].folder)
        assertEquals("kahf", hits[1].folder)
    }

    @Test fun arabicDigitsMatchLatinDigits() {
        val hits = ReuploadMatcher.rank(listOf(f("/v/الحلقة 11.mp4"), f("/v/الحلقة 12.mp4")), video("x"), "الحلقة ١١")
        assertEquals("الحلقة 11.mp4", names(hits)[0])
    }

    @Test fun theScanMatchesArabicNamesWrittenAnotherWay() {
        val check = ReuploadMatcher.check(video("خطبة الجمعة: الصبر"), "خطبه الجمعه الصبر.mp4", 100)
        assertEquals(ReuploadMatchReason.TITLE, check.reason)
        assertFalse(check.warn)
    }

    // ---- After a pick (mobile) ----

    @Test fun theSameNameAndSizeIsNotWarnedAbout() {
        val check = ReuploadMatcher.check(video("Friday khutbah", original = "Khutbah 12.MP4", size = 5000), "khutbah_12.mp4", 5000)
        assertEquals(ReuploadMatchReason.NAME_AND_SIZE, check.reason)
        assertFalse(check.warn)
    }

    @Test fun aRenamedFileOfTheKeptSizeIsNotWarnedAbout() {
        // The Photo Picker often gives camera names: the size vouches for it
        val check = ReuploadMatcher.check(video("Friday khutbah", original = "khutbah.mp4", size = 5000), "VID_20241201_1200.mp4", 5000)
        assertEquals(ReuploadMatchReason.SIZE, check.reason)
        assertFalse(check.warn)
    }

    @Test fun anotherSizeIsWarnedAboutEvenWithTheSameName() {
        val check = ReuploadMatcher.check(video("Friday khutbah", original = "khutbah.mp4", size = 5000), "khutbah.mp4", 4000)
        assertEquals(ReuploadMatchReason.FILENAME, check.reason)
        assertTrue(check.sizeDiffers)
        assertTrue(check.warn)
    }

    @Test fun anotherNameWithNoKeptSizeIsWarnedAbout() {
        val check = ReuploadMatcher.check(video("Friday khutbah", original = "khutbah.mp4"), "holiday.mp4", 4000)
        assertNull(check.reason)
        assertTrue(check.nameDiffers)
        assertFalse(check.sizeDiffers)
        assertTrue(check.warn)
    }

    @Test fun theTitleInAnyLanguageIsAName() {
        val v = video("Friday khutbah", localized = mapOf("ar" to "خطبة الجمعة"))
        assertFalse(ReuploadMatcher.check(v, "خطبه الجمعه.mov", 1).warn)
    }

    @Test fun onlyAFailedUploadNeedsUploadingAgain() {
        assertTrue(video("x").needsUploadAgain)
        assertFalse(video("x").copy(failureRecovery = "process_again").needsUploadAgain)
        assertFalse(video("x").copy(failureKind = "publish").needsUploadAgain)
        assertFalse(video("x").copy(status = ContentStatus.PUBLISHED).needsUploadAgain)
    }
}
