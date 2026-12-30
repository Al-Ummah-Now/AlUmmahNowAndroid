package net.alummahnow.feature.upload

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.Instant
import java.time.ZoneId
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.UploadItem
import net.alummahnow.core.bridge.studio.UploadNotice
import net.alummahnow.core.bridge.studio.UploadPhase
import net.alummahnow.core.bridge.studio.UploadStop
import net.alummahnow.core.bridge.studio.UploadWaiting
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.displayLocale
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.titleTooLongText

internal enum class RowTone { PLAIN, NEEDS_YOU, STOPPED, DONE }

internal enum class RowButton { SIGN_IN, CHOOSE, AGAIN, TERMS, TIME, EDIT }

/** What an upload's row says: its [main] sentence, a quieter [second] one, and the button for what comes next. */
internal data class UploadRow(
    val main: String,
    val second: String? = null,
    val tone: RowTone = RowTone.PLAIN,
    val icon: ImageVector? = null,
    val button: RowButton? = null
)

/** What a row depends on besides its upload. */
internal data class RowContext(
    val nowMs: Long,
    val zone: ZoneId = ZoneId.systemDefault(),
    /** The server refused it because the Terms are not accepted. */
    val termsRefused: Boolean = false,
    /** Another upload is on a slow line: this one starts after it. */
    val slowLine: Boolean = false,
    /** The file chosen for it was another one. */
    val otherFile: Boolean = false,
    /** Why the publish time chosen for it can't be taken. */
    val timeProblem: String? = null,
    /** What the server says of a finished upload's video; null until it did. */
    val videoStatus: ContentStatus? = null,
    /** This person can open its editor from here. */
    val canEdit: Boolean = false
)

/** The share the server has saved, never rounded up to one it hasn't. */
internal fun savedPercent(item: UploadItem): Double =
    if (item.totalBytes <= 0) 0.0 else (item.sentBytes * PERCENT / item.totalBytes).coerceIn(0, PERCENT) / PERCENT.toDouble()

internal fun Resources.savedPercentText(item: UploadItem): String = AunFormat.percent(savedPercent(item), displayLocale())

internal fun Resources.uploadRow(item: UploadItem, context: RowContext): UploadRow = when (item.phase) {
    UploadPhase.PREPARING -> UploadRow(getString(R.string.upload_phase_preparing))
    UploadPhase.FINISHING -> UploadRow(getString(R.string.upload_phase_finishing))
    UploadPhase.CANCELLED -> UploadRow(getString(R.string.upload_phase_cancelled))
    UploadPhase.DONE -> doneRow(item, context)
    UploadPhase.QUEUED -> UploadRow(
        getString(R.string.upload_turn),
        when {
            item.sentBytes > 0 -> savedText(item)
            context.slowLine -> getString(R.string.upload_turn_slow)
            else -> null
        },
        icon = Icons.Outlined.HourglassEmpty
    )
    UploadPhase.UPLOADING -> uploadingRow(item)
    UploadPhase.PAUSED -> {
        val paused = aunString(R.string.upload_paused, savedPercentText(item))
        expiring(item, context, paused) ?: UploadRow(paused, icon = Icons.Outlined.Pause)
    }
    UploadPhase.WAITING -> waitingRow(item, context)
    UploadPhase.FAILED -> stoppedRow(item, context)
}

private fun Resources.doneRow(item: UploadItem, context: RowContext): UploadRow {
    val edit = RowButton.EDIT.takeIf { context.canEdit && item.videoId != null && context.videoStatus != ContentStatus.DELETED }
    return when (item.notice) {
        UploadNotice.PUBLISH_TIME_PASSED -> UploadRow(
            getString(R.string.upload_publish_passed),
            context.timeProblem ?: getString(R.string.upload_phase_done),
            RowTone.NEEDS_YOU,
            Icons.Outlined.Schedule,
            RowButton.TIME
        )
        UploadNotice.SETTINGS_NOT_SAVED ->
            UploadRow(getString(R.string.upload_settings_left), tone = RowTone.NEEDS_YOU, icon = Icons.Outlined.Info, button = edit)
        null -> when (context.videoStatus) {
            null, ContentStatus.PROCESSING, ContentStatus.DELETED ->
                UploadRow(getString(R.string.upload_phase_done), tone = RowTone.DONE, icon = Icons.Outlined.CheckCircle, button = edit)
            ContentStatus.FAILED -> UploadRow(
                getString(DesignR.string.notification_uploadFailed),
                tone = RowTone.STOPPED,
                icon = Icons.Outlined.ErrorOutline,
                button = edit
            )
            else -> UploadRow(
                getString(DesignR.string.notification_uploadReady),
                tone = RowTone.DONE,
                icon = Icons.Outlined.CheckCircle,
                button = edit
            )
        }
    }
}

/** "42% uploaded, about 3 hours left", without the time while it can't be told. */
internal fun Resources.uploadedText(percent: String, secondsLeft: Long?): String =
    if (secondsLeft == null) {
        aunString(R.string.upload_up_only, percent)
    } else {
        aunString(R.string.upload_up, percent, timeLeftText(secondsLeft))
    }

private fun Resources.uploadingRow(item: UploadItem): UploadRow = UploadRow(
    if (item.resumed) {
        aunString(R.string.upload_resumed, savedPercentText(item))
    } else {
        uploadedText(savedPercentText(item), item.secondsLeft)
    },
    getString(R.string.upload_slow).takeIf { item.slow }
)

private fun Resources.waitingRow(item: UploadItem, context: RowContext): UploadRow {
    val saved = savedText(item).takeIf { item.sentBytes > 0 }
    return when (item.waiting) {
        UploadWaiting.SIGN_IN -> UploadRow(
            getString(R.string.upload_sign_in),
            expiryText(item, context) ?: saved,
            RowTone.NEEDS_YOU,
            Icons.Outlined.Person,
            RowButton.SIGN_IN
        )
        UploadWaiting.LATER -> planRow((item.retryAtMs ?: context.nowMs) - context.nowMs)
        UploadWaiting.INTERNET, null -> expiring(item, context, getString(R.string.upload_offline))
            ?: UploadRow(getString(R.string.upload_offline), saved, icon = Icons.Outlined.WifiOff)
    }
}

private fun Resources.planRow(waitMs: Long?) = UploadRow(
    getString(R.string.upload_plan),
    waitMs?.takeIf { it > 0 }?.let(::tryAgainText),
    RowTone.STOPPED,
    Icons.Outlined.Schedule,
    RowButton.AGAIN
)

private fun Resources.stoppedRow(item: UploadItem, context: RowContext): UploadRow {
    val noRoom = item.noRoom
    fun stopped(text: Int, second: Int?, icon: ImageVector, button: RowButton? = null) =
        UploadRow(getString(text), second?.let(::getString), RowTone.STOPPED, icon, button)
    return when {
        noRoom != null -> UploadRow(
            aunString(R.string.upload_no_room_row, fileSizeLabel(noRoom.neededBytes), fileSizeLabel(noRoom.freeBytes)),
            tone = RowTone.STOPPED,
            icon = Icons.Outlined.ErrorOutline,
            button = RowButton.AGAIN
        )
        item.isTitleTooLong -> UploadRow(titleTooLongText(VideoTitle.MAX), tone = RowTone.STOPPED, icon = Icons.Outlined.ErrorOutline)
        context.termsRefused || item.stop == UploadStop.TERMS -> UploadRow(
            getString(R.string.upload_terms_need),
            tone = RowTone.NEEDS_YOU,
            icon = Icons.Outlined.Info,
            button = RowButton.TERMS
        )
        item.stop == UploadStop.FILE_GONE -> stopped(
            R.string.upload_gone,
            if (context.otherFile) R.string.upload_gone_same else R.string.upload_gone_do,
            FileGoneIcon,
            RowButton.CHOOSE
        )
        item.stop == UploadStop.DELETED -> stopped(R.string.upload_deleted, null, Icons.Outlined.Delete)
        item.stop == UploadStop.PLAN -> planRow(null)
        item.stop == UploadStop.TOO_LARGE -> stopped(R.string.upload_large, R.string.upload_large_do, Icons.Outlined.ErrorOutline)
        item.stop == UploadStop.ACCOUNT || item.isRefused ->
            stopped(R.string.upload_account, null, Icons.Outlined.ErrorOutline, RowButton.AGAIN)
        else -> stopped(R.string.upload_stopped, null, Icons.Outlined.ErrorOutline, RowButton.AGAIN)
    }
}

private fun Resources.savedText(item: UploadItem): String = aunString(R.string.upload_saved, savedPercentText(item))

/** In the last two days before the server removes it, the day comes first. */
private fun Resources.expiring(item: UploadItem, context: RowContext, second: String): UploadRow? =
    expiryText(item, context)?.let { UploadRow(it, second, RowTone.NEEDS_YOU, Icons.Outlined.Schedule) }

private fun Resources.expiryText(item: UploadItem, context: RowContext): String? {
    val today = Instant.ofEpochMilli(context.nowMs).atZone(context.zone).toLocalDate()
    val day = item.finishBy?.takeIf { it in today..today.plusDays(EXPIRES_SOON_DAYS) } ?: return null
    return aunString(R.string.upload_expires, AunFormat.monthDay(day, displayLocale()))
}

internal fun Resources.timeLeftText(seconds: Long): String {
    if (seconds < MINUTE) return getString(R.string.upload_left_moment)
    return inUnits(
        seconds,
        R.plurals.upload_left_minutes,
        R.plurals.upload_left_hours,
        R.plurals.upload_left_days
    )
}

private fun Resources.tryAgainText(waitMs: Long): String = inUnits(
    maxOf(waitMs / MS, MINUTE),
    R.plurals.upload_again_minutes,
    R.plurals.upload_again_hours,
    R.plurals.upload_again_days
)

/** [seconds] in the largest unit that fits, rounded to the nearest whole one. */
private fun Resources.inUnits(seconds: Long, minutes: Int, hours: Int, days: Int): String {
    val m = (seconds + MINUTE / 2) / MINUTE
    val h = (m + MINUTE / 2) / MINUTE
    val (unit, count) = when {
        m < MINUTE -> minutes to m
        h < HOURS -> hours to h
        else -> days to (h + HOURS / 2) / HOURS
    }
    return aunPlural(unit, count.toInt(), count.toInt())
}

private const val PERCENT = 100L
private const val MS = 1_000L
private const val MINUTE = 60L
private const val HOURS = 24L
private const val EXPIRES_SOON_DAYS = 2L
