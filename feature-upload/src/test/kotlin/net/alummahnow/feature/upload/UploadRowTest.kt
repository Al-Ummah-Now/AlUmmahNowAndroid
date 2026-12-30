package net.alummahnow.feature.upload

import android.app.Notification
import android.app.NotificationManager
import android.content.res.Resources
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The approved words for every state of an upload, on its row and in the notification, in both languages. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = UploadTestApplication::class)
class UploadRowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val now = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()
    private val context = RowContext(now, ZoneOffset.UTC)
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Before fun allowNotifications() = shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

    /** Direction marks and isolates are left out: they don't show. */
    private fun visible(text: CharSequence?) = text.toString().filterNot { it in "\u061C\u200E\u200F\u2066\u2067\u2068\u2069" }

    private fun resources(arabic: Boolean): Resources {
        RuntimeEnvironment.setQualifiers(if (arabic) "ar-ldrtl" else "en-ldltr")
        return app.resources
    }

    private fun item(phase: UploadPhase, percent: Long = 42) = UploadItem("q1", "Friday khutbah", phase, percent, 100, "v", null)

    private fun says(item: UploadItem, en: Pair<String, String?>, ar: Pair<String, String?>, context: RowContext = this.context) {
        for ((arabic, texts) in listOf(false to en, true to ar)) {
            val row = resources(arabic).uploadRow(item, context)
            assertEquals(texts.first, visible(row.main))
            assertEquals(texts.second, row.second?.let(::visible))
        }
    }

    @Test fun moving() {
        val up = item(UploadPhase.UPLOADING)
        says(up, "42% uploaded" to null, "رُفع ٤٢٪" to null)
        says(
            up.copy(secondsLeft = 3 * 3600, slow = true),
            "42% uploaded, about 3 hours left" to "Your internet is slow. Your video is still uploading.",
            "رُفع ٤٢٪، بقي نحو ٣ ساعات" to "الإنترنت بطيء لديك، والرفع مستمر."
        )
        says(up.copy(resumed = true, secondsLeft = 60), "Continuing from 42%" to null, "يُكمل الرفع من ٤٢٪" to null)
        says(
            item(UploadPhase.DONE, 100),
            "Uploaded. We’re getting the video ready." to null,
            "اكتمل الرفع. نجهّز المرئي الآن." to null
        )
    }

    @Test fun afterItIsUploaded() {
        val done = item(UploadPhase.DONE, 100)
        val may = context.copy(canEdit = true)
        val uploaded = "Uploaded. We’re getting the video ready." to null
        val arUploaded = "اكتمل الرفع. نجهّز المرئي الآن." to null
        says(done, uploaded, arUploaded, may.copy(videoStatus = ContentStatus.PROCESSING))
        val ready = "Your video has finished processing" to null
        for (status in listOf(ContentStatus.PUBLISHED, ContentStatus.SCHEDULED, ContentStatus.DRAFTS, ContentStatus.IN_REVIEW)) {
            says(done, ready, "اكتملت معالجة مرئيك" to null, may.copy(videoStatus = status))
        }
        says(done, "Your video could not be processed" to null, "تعذّرت معالجة مرئيك" to null, may.copy(videoStatus = ContentStatus.FAILED))
        fun button(item: UploadItem, context: RowContext) = resources(false).uploadRow(item, context).button
        assertEquals(RowButton.EDIT, button(done, may))
        assertEquals(RowButton.EDIT, button(done, may.copy(videoStatus = ContentStatus.PUBLISHED)))
        assertEquals(RowButton.EDIT, button(done, may.copy(videoStatus = ContentStatus.FAILED)))
        assertEquals(RowButton.EDIT, button(done.copy(notice = UploadNotice.SETTINGS_NOT_SAVED), may))
        assertEquals(RowButton.TIME, button(done.copy(notice = UploadNotice.PUBLISH_TIME_PASSED), may))
        assertNull(button(done, context))
        assertNull(button(done, may.copy(videoStatus = ContentStatus.DELETED)))
        assertNull(button(done.copy(videoId = null), may))
    }

    @Test fun waiting() {
        says(
            item(UploadPhase.WAITING).copy(waiting = UploadWaiting.INTERNET),
            "Waiting for internet. Your upload will continue on its own." to "42% is saved.",
            "بانتظار الإنترنت. سيُكمل الرفع تلقائيًا." to "حُفظ ٤٢٪."
        )
        says(item(UploadPhase.QUEUED), "Waiting its turn" to "42% is saved.", "بانتظار دوره" to "حُفظ ٤٢٪.")
        says(item(UploadPhase.QUEUED, 0), "Waiting its turn" to null, "بانتظار دوره" to null)
        says(
            item(UploadPhase.QUEUED, 0),
            "Waiting its turn" to "On slow internet, videos upload one at a time.",
            "بانتظار دوره" to "عند بطء الإنترنت تُرفع المرئيات واحدًا بعد الآخر.",
            context.copy(slowLine = true)
        )
        says(item(UploadPhase.PAUSED), "Paused. 42% is saved." to null, "متوقف مؤقتًا. حُفظ ٤٢٪." to null)
    }

    @Test fun needsThePerson() {
        says(
            item(UploadPhase.WAITING).copy(waiting = UploadWaiting.SIGN_IN),
            "Sign in to finish this upload." to "42% is saved.",
            "سجّل الدخول لإكمال هذا الرفع." to "حُفظ ٤٢٪."
        )
        says(
            item(UploadPhase.WAITING, 0).copy(waiting = UploadWaiting.LATER, retryAtMs = now + 5 * hour),
            "Your channel can’t take more videos right now." to "Try again in 5 hours.",
            "لا يمكن لقناتك استقبال مرئيات أخرى الآن." to "أعد المحاولة بعد ٥ ساعات."
        )
        val paused = item(UploadPhase.PAUSED).copy(finishBy = LocalDate.of(2026, 12, 31))
        says(paused, "Paused. 42% is saved." to null, "متوقف مؤقتًا. حُفظ ٤٢٪." to null)
        val expiring = "Finish it by December 31, or it is removed." to "Paused. 42% is saved."
        val expiringAr = "أكمله قبل نهاية ٣١ ديسمبر، وإلا أُزيل." to "متوقف مؤقتًا. حُفظ ٤٢٪."
        says(paused, expiring, expiringAr, context.copy(nowMs = now + day))
        // The day is the same one everywhere
        for (zone in listOf("Pacific/Kiritimati", "Pacific/Pago_Pago")) {
            says(paused, expiring, expiringAr, RowContext(now + 2 * day, ZoneId.of(zone)))
        }
    }

    @Test fun stopped() {
        val failed = item(UploadPhase.FAILED, 0)
        fun because(stop: UploadStop?, en: Pair<String, String?>, ar: Pair<String, String?>, button: RowButton?) {
            says(failed.copy(stop = stop), en, ar)
            assertEquals(button, resources(false).uploadRow(failed.copy(stop = stop), context).button)
        }
        because(
            UploadStop.FILE_GONE,
            "The video file is no longer on this device." to "Choose it again to finish the upload.",
            "لم يعد ملف المرئي موجودًا على هذا الجهاز." to "اختره من جديد لإكمال الرفع.",
            RowButton.CHOOSE
        )
        because(
            UploadStop.TERMS,
            "Agree to the Creator Terms to start this upload." to null,
            "وافق على شروط المنشئين لبدء هذا الرفع." to null,
            RowButton.TERMS
        )
        because(
            UploadStop.DELETED,
            "This video was deleted, so its upload stopped." to null,
            "حُذف هذا المرئي، فتوقف رفعه." to null,
            null
        )
        because(
            UploadStop.TOO_LARGE,
            "This video is too large for your channel." to "Choose a smaller file.",
            "هذا المرئي أكبر مما تسمح به قناتك." to "اختر ملفًا أصغر.",
            null
        )
        because(
            UploadStop.ACCOUNT,
            "This account can’t upload right now." to null,
            "لا يمكن الرفع من هذا الحساب الآن." to null,
            RowButton.AGAIN
        )
        because(null, "The upload stopped." to null, "توقف الرفع." to null, RowButton.AGAIN)
        says(
            failed.copy(stop = UploadStop.FILE_GONE),
            "The video file is no longer on this device." to "Choose the same video file to continue.",
            "لم يعد ملف المرئي موجودًا على هذا الجهاز." to "اختر ملف المرئي نفسه للمتابعة.",
            context.copy(otherFile = true)
        )
    }

    @Test fun finishedWithSomethingToSay() {
        val done = item(UploadPhase.DONE, 100)
        val passed = done.copy(notice = UploadNotice.PUBLISH_TIME_PASSED)
        says(
            passed,
            "The publish time has passed. Choose a new one." to "Uploaded. We’re getting the video ready.",
            "مضى وقت النشر. اختر وقتًا جديدًا." to "اكتمل الرفع. نجهّز المرئي الآن."
        )
        assertEquals(RowButton.TIME, resources(false).uploadRow(passed, context).button)
        val soon = "Pick a time at least 5 minutes from now."
        assertEquals(soon, resources(false).uploadRow(passed, context.copy(timeProblem = soon)).second)
        val other = done.copy(notice = UploadNotice.SETTINGS_NOT_SAVED)
        says(
            other,
            "Uploaded, but its language, playlists or schedule was not saved. Set it in Content." to null,
            "اكتمل الرفع، لكن لم تُحفظ لغة المرئي أو قوائم تشغيله أو موعد نشره. اضبطها من صفحة المحتوى." to null
        )
        assertNull(resources(false).uploadRow(other, context).button)
    }

    @Test fun timeLeft() {
        val minute = 60L
        val seconds = listOf(30L, minute, 2 * minute, 4 * minute, 12 * minute, 3600L, 7200L, 10_800L, 50_400L, 86_400L, 172_800L, 259_200L)
        assertEquals(
            listOf(
                "less than a minute left", "about 1 minute left", "about 2 minutes left", "about 4 minutes left",
                "about 12 minutes left", "about 1 hour left", "about 2 hours left", "about 3 hours left",
                "about 14 hours left", "about 1 day left", "about 2 days left", "about 3 days left"
            ),
            seconds.map { visible(resources(false).timeLeftText(it)) }
        )
        assertEquals(
            listOf(
                "بقي أقل من دقيقة", "بقي نحو دقيقة", "بقي نحو دقيقتين", "بقي نحو ٤ دقائق", "بقي نحو ١٢ دقيقة",
                "بقي نحو ساعة", "بقي نحو ساعتين", "بقي نحو ٣ ساعات", "بقي نحو ١٤ ساعة", "بقي نحو يوم",
                "بقي نحو يومين", "بقي نحو ٣ أيام"
            ),
            seconds.map { visible(resources(true).timeLeftText(it)) }
        )
    }

    @Test fun aShareIsNeverRoundedUp() {
        val nearly = UploadItem("q1", "t", UploadPhase.UPLOADING, 999, 1000, "v", null)
        assertEquals("99% uploaded", visible(resources(false).uploadRow(nearly, context).main))
    }

    private fun Notification.title() = visible(extras.getCharSequence(Notification.EXTRA_TITLE))
    private fun Notification.text() = visible(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))

    @Test fun progressNotification() {
        resources(false)
        fun shown(vararg items: UploadItem) = UploadNotifications.progressNotification(app, items.toList()).let { it.title() to it.text() }
        val up = item(UploadPhase.UPLOADING).copy(secondsLeft = 10_800)
        assertEquals("Uploading “Friday khutbah”" to "42% uploaded, about 3 hours left", shown(up))
        assertEquals("42% uploaded, about 3 hours left\nSlow internet. Still uploading.", shown(up.copy(slow = true)).second)
        assertEquals("Uploading 2 videos" to "21% uploaded, about 8 hours left", shown(up, item(UploadPhase.QUEUED, 0).copy(id = "q2")))
        val offline = item(UploadPhase.WAITING).copy(waiting = UploadWaiting.INTERNET)
        assertEquals("Waiting for internet" to "Your upload will continue on its own. 42% is saved.", shown(offline))
        assertEquals(
            "Waiting for internet",
            shown(offline, item(UploadPhase.QUEUED, 0).copy(id = "q2")).first
        )
    }

    private fun posted(id: Int) = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(id)

    @Test fun whatIsSaidAtTheEnd() {
        resources(false)
        val old = item(UploadPhase.DONE, 100).copy(id = "old")
        val run = UploadRun()
        run.update(listOf(old, item(UploadPhase.UPLOADING)))
        UploadNotifications.notifyEnded(app, run)
        assertNull("one that ended before is no news", posted(4102))

        run.update(
            listOf(
                old,
                item(UploadPhase.DONE, 100),
                item(UploadPhase.WAITING, 68).copy(id = "q2", title = "Tafsir", waiting = UploadWaiting.SIGN_IN),
                item(UploadPhase.FAILED, 0).copy(id = "q3", title = "The night prayer", stop = UploadStop.FILE_GONE)
            )
        )
        UploadNotifications.notifyEnded(app, run)
        assertEquals("“Friday khutbah” is uploaded" to "We’re getting it ready.", posted(4102).let { it.title() to it.text() })
        assertEquals(
            "Sign in to finish your upload" to "“Tafsir” is 68% uploaded and saved.",
            posted(UploadNotifications.SIGN_IN_NOTIFICATION_ID).let { it.title() to it.text() }
        )
        assertEquals(
            "An upload stopped" to "The file of “The night prayer” is no longer on this phone. Choose it again to finish.",
            posted(UploadNotifications.STOPPED_NOTIFICATION_ID).let { it.title() to it.text() }
        )
        run.update(run.items + item(UploadPhase.DONE, 100).copy(id = "q4") + item(UploadPhase.DONE, 100).copy(id = "q5"))
        UploadNotifications.notifyEnded(app, run)
        assertEquals("3 videos uploaded" to "We’re getting them ready.", posted(4102).let { it.title() to it.text() })
    }

    @Test fun whatIsSaidWhenTheSystemOrThePersonStopsTheWork() {
        resources(false)
        val items = listOf(item(UploadPhase.UPLOADING))
        val id = UploadNotifications.WAITING_NOTIFICATION_ID
        UploadNotifications.notifyInterrupted(app, items, byPerson = false)
        val waiting = "Waiting for internet" to "Your upload will continue on its own. 42% is saved."
        assertEquals(waiting, posted(id).let { it.title() to it.text() })
        UploadNotifications.notifyInterrupted(app, items, byPerson = true)
        assertEquals("Upload paused" to "42% is saved. Open Studio to continue.", posted(id).let { it.title() to it.text() })
        UploadNotifications.started(app)
        assertNull(posted(id))
        UploadNotifications.notifyInterrupted(app, listOf(item(UploadPhase.PAUSED)), byPerson = false)
        assertTrue("nothing was under way", posted(id) == null)
    }
}
