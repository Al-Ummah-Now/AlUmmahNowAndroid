package net.alummahnow.design.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import net.alummahnow.design.R
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale

/** The times a video can be set to publish itself at, as the server takes them. */
object PublishTime {
    val MIN_AHEAD: Duration = Duration.ofMinutes(5)
    private val MAX_AHEAD: Duration = Duration.ofDays(365)
    private const val DEFAULT_HOUR = 9

    /** Why [at] can't be the publish time, for [publishTimeText]; null when it can. */
    @StringRes
    fun problem(now: Instant, at: Instant): Int? {
        val ahead = Duration.between(now, at)
        return when {
            ahead < MIN_AHEAD -> R.string.aun_publish_time_soon
            ahead > MAX_AHEAD -> R.string.aun_publish_time_far
            else -> null
        }
    }

    /** What the dialogs open on before a time was chosen: tomorrow morning. */
    fun default(now: Instant, zone: ZoneId): ZonedDateTime =
        ZonedDateTime.ofInstant(now, zone).plusDays(1).withHour(DEFAULT_HOUR).withMinute(0).withSecond(0).withNano(0)
}

/** A [PublishTime.problem] with the number it names. */
@Composable
fun publishTimeText(@StringRes problem: Int): String =
    if (problem == R.string.aun_publish_time_soon) aunString(problem, PublishTime.MIN_AHEAD.toMinutes()) else aunString(problem)

/** Asks for a day and then a time, starting from [base]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeDialogs(base: ZonedDateTime, onPicked: (ZonedDateTime) -> Unit, onDismiss: () -> Unit) {
    var pickTime by remember { mutableStateOf<ZonedDateTime?>(null) }
    val day = pickTime
    if (day == null) {
        val dateState =
            rememberDatePickerState(initialSelectedDateMillis = base.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen =
                            dateState.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                                ?: base.toLocalDate()
                        pickTime = base.with(chosen)
                    },
                    modifier = Modifier.testTag("date-next")
                ) { Text(stringResource(R.string.aun_next)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.aun_cancel)) } }
        ) { DatePicker(dateState, Modifier.verticalScroll(rememberScrollState())) }
    } else {
        val timeState = rememberTimePickerState(initialHour = day.hour, initialMinute = day.minute)
        WithDefaultNumerals {
            AlertDialog(
                onDismissRequest = onDismiss,
                // The platform's width takes the whole of a small phone, edge to edge
                properties = DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier.padding(horizontal = 24.dp),
                confirmButton = {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onPicked(day.withHour(timeState.hour).withMinute(timeState.minute))
                        },
                        modifier = Modifier.testTag("time-done")
                    ) { Text(stringResource(R.string.aun_done)) }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.aun_cancel)) } },
                text = { TimePicker(timeState, Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) }
            )
        }
    }
}

/**
 * Material's clock takes its digits from [Locale.getDefault], which has 0–9 for Arabic in some regions, and nothing else
 * sets them. While [content] is there the default says which: ٠–٩ in Arabic, as everywhere in the app.
 */
@Composable
private fun WithDefaultNumerals(content: @Composable () -> Unit) {
    val locale = AunFormat.numberingLocale(currentLocale())
    if (locale != currentLocale()) {
        val before = remember(locale) { Locale.getDefault().also { Locale.setDefault(locale) } }
        DisposableEffect(locale) {
            onDispose { if (Locale.getDefault() == locale) Locale.setDefault(before) }
        }
    }
    content()
}
