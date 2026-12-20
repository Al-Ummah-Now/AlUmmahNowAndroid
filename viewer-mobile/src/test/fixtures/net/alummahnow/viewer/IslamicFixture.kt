package net.alummahnow.viewer

import java.time.LocalDate
import java.time.LocalTime
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.feature.viewer.islamic.IslamicCity
import net.alummahnow.feature.viewer.islamic.IslamicExperience
import net.alummahnow.feature.viewer.islamic.IslamicPrefs
import net.alummahnow.feature.viewer.islamic.IslamicSwitches
import net.alummahnow.feature.viewer.islamic.Prayer
import net.alummahnow.feature.viewer.islamic.PrayerDay
import net.alummahnow.fixtures.BrandChannel

/**
 * The E21 design fixture (review-shots/islamic-features-design/BRIEF.md): Cairo (Qibla 136°), the Egyptian General
 * Authority of Survey, one fixed day and a clock pinned at 2:00 PM, so Asr (2:47 PM) is next "in 47 min". The Ramadan
 * season is forced on so its rail can be shown out of season.
 */
object IslamicFixture {
    val DATE: LocalDate = LocalDate.of(2026, 12, 12)
    val CLOCK: LocalTime = LocalTime.of(14, 0)

    val cairo = IslamicCity("eg-cairo", LocalizedText("Cairo", mapOf("ar" to "القاهرة")), qiblaDegrees = 136)

    val day = PrayerDay(
        DATE,
        mapOf(
            Prayer.FAJR to LocalTime.of(5, 12),
            Prayer.SUNRISE to LocalTime.of(6, 42),
            Prayer.DHUHR to LocalTime.of(11, 58),
            Prayer.ASR to LocalTime.of(14, 47),
            Prayer.MAGHRIB to LocalTime.of(17, 1),
            Prayer.ISHA to LocalTime.of(18, 25)
        ),
        LocalizedText("Egyptian General Authority of Survey", mapOf("ar" to "الهيئة المصرية العامة للمساحة"))
    )

    /** The section switched on: Cairo chosen, reminders for Fajr and Maghrib, pause, Qibla, Hijri and Ramadan on. */
    val on = IslamicPrefs(
        enabled = true,
        city = cairo,
        reminders = setOf(Prayer.FAJR, Prayer.MAGHRIB),
        pauseAtPrayer = true,
        qibla = true,
        hijri = true,
        ramadan = true
    )

    /** The season's rail: the Ramadan video first, then the channel's other uploads. */
    private val rail = listOf(BrandChannel.ramadan) + BrandChannel.published.filterNot { it == BrandChannel.ramadan }

    fun experience(arabic: Boolean, enabled: Boolean = true, salah: Prayer? = null, ramadan: Boolean = true) = IslamicExperience(
        initial = if (enabled) on.copy(ramadan = ramadan) else IslamicPrefs(),
        switches = IslamicSwitches.ALL_ON,
        day = day,
        now = { DATE.atTime(CLOCK) },
        seasonActive = true,
        seasonRail = rail.map { BrandChannel.summary(it, arabic) },
        salahDue = salah
    )
}
