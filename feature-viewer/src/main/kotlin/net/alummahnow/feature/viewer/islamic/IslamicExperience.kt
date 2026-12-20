package net.alummahnow.feature.viewer.islamic

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.VideoSummary

/** The five prayers and sunrise, in the order of the day (E21 §4, 21.1). Sunrise is a time, not a prayer. */
enum class Prayer {
    FAJR,
    SUNRISE,
    DHUHR,
    ASR,
    MAGHRIB,
    ISHA;

    val isPrayer: Boolean get() = this != SUNRISE

    companion object {
        val prayers: List<Prayer> = entries.filter { it.isPrayer }
    }
}

/** Asr time: the majority (shadow length one) or Hanafi (shadow length two). */
enum class AsrMethod { STANDARD, HANAFI }

/**
 * The admin kill switches of the feature-registry group `islamic` (E21 §6). A row of the viewer's Islamic features
 * section exists only while its switch is on; with all four off the section is not shown at all.
 */
data class IslamicSwitches(
    val prayerTimes: Boolean = false,
    val qibla: Boolean = false,
    val hijriCalendar: Boolean = false,
    val ramadanMode: Boolean = false
) {
    val any: Boolean get() = prayerTimes || qibla || hijriCalendar || ramadanMode

    companion object {
        val ALL_ON = IslamicSwitches(prayerTimes = true, qibla = true, hijriCalendar = true, ramadanMode = true)
    }
}

/** A city of the bundled catalogue (E21-D3): only its id leaves the device. [qiblaDegrees] is computed on the device. */
data class IslamicCity(val id: String, val name: LocalizedText, val qiblaDegrees: Int)

/**
 * The viewer's choices for the Islamic features, kept per device (and synced through `profile.islamic` when signed
 * in). [enabled] is the master switch: off by default, and while off nothing Islamic shows anywhere in the app.
 */
data class IslamicPrefs(
    val enabled: Boolean = false,
    val city: IslamicCity? = null,
    /** Automatic picks the method of the city's country; the method itself comes with the day's times. */
    val methodAutomatic: Boolean = true,
    val asr: AsrMethod = AsrMethod.STANDARD,
    /** Prayers with a reminder; each one is off until the viewer turns it on (10 minutes before when first enabled). */
    val reminders: Set<Prayer> = emptySet(),
    val reminderMinutes: Int = DEFAULT_REMINDER_MINUTES,
    val pauseAtPrayer: Boolean = false,
    val qibla: Boolean = true,
    val hijri: Boolean = true,
    /** Days added to the provider's Hijri date, −2…+2 (local moon sighting). */
    val hijriShift: Int = 0,
    /** On once the master switch is on (UNIFY §2); the rail itself only shows in season. */
    val ramadan: Boolean = true
) {
    companion object {
        const val DEFAULT_REMINDER_MINUTES = 10
        val HIJRI_SHIFTS = -2..2
    }
}

/** One day of times for the chosen city, as the city proxy answers it (E21 §3), with the method it used. */
data class PrayerDay(val date: LocalDate, val times: Map<Prayer, LocalTime>, val method: LocalizedText)

/**
 * The Islamic experience of one device: the viewer's [prefs], the admin [switches], today's [day] for the chosen city,
 * the active season (Ramadan) with its curated rail, and the prayer whose time has just come while a video played
 * ([salahDue], which shows the "Time for salah" card on the paused player).
 *
 * [now] is the device clock; screenshot tests pin it.
 */
class IslamicExperience(
    initial: IslamicPrefs,
    val switches: IslamicSwitches,
    val day: PrayerDay?,
    val now: () -> LocalDateTime,
    val seasonActive: Boolean = false,
    val seasonRail: List<VideoSummary> = emptyList(),
    salahDue: Prayer? = null
) {
    private val state = MutableStateFlow(initial)
    val prefs: StateFlow<IslamicPrefs> = state.asStateFlow()

    private val due = MutableStateFlow(salahDue)
    val salah: StateFlow<Prayer?> = due.asStateFlow()

    fun update(change: (IslamicPrefs) -> IslamicPrefs) = state.update(change)

    fun dismissSalah() {
        due.value = null
    }
}

/** What each surface may show for [prefs] under [switches]. Nothing at all while the master switch is off. */
data class IslamicVisibility(val prefs: IslamicPrefs, val switches: IslamicSwitches, val hasDay: Boolean, val seasonActive: Boolean) {
    private val on get() = prefs.enabled && switches.any
    val prayerTimes: Boolean get() = on && switches.prayerTimes && prefs.city != null && hasDay
    val qibla: Boolean get() = on && switches.qibla && prefs.qibla && prefs.city != null
    val hijri: Boolean get() = on && switches.hijriCalendar && prefs.hijri
    val ramadan: Boolean get() = on && switches.ramadanMode && switches.prayerTimes && switches.hijriCalendar && prefs.ramadan &&
        seasonActive
    val pause: Boolean get() = on && switches.prayerTimes && prefs.pauseAtPrayer
}

fun IslamicExperience.visibility(prefs: IslamicPrefs): IslamicVisibility =
    IslamicVisibility(prefs, switches, day != null, seasonActive)

/** The next prayer after [at] (sunrise is skipped) and the minutes until it; after Isha, tomorrow's Fajr. */
fun PrayerDay.next(at: LocalDateTime): Pair<Prayer, Long>? {
    val clock = at.toLocalTime()
    val today = Prayer.prayers.firstOrNull { p -> times[p]?.isAfter(clock) == true }
    if (today != null) {
        val time = times.getValue(today)
        return today to java.time.Duration.between(clock, time).toMinutes()
    }
    val fajr = times[Prayer.FAJR] ?: return null
    val minutes = java.time.Duration.between(at, at.toLocalDate().plusDays(1).atTime(fajr)).toMinutes()
    return Prayer.FAJR to minutes
}
