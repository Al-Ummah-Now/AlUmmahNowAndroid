package net.alummahnow.admin.widgets

import android.content.res.Resources
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import net.alummahnow.admin.R
import net.alummahnow.admin.board.PERIODS
import net.alummahnow.core.bridge.admin.AdminContent
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminFigurePart
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminHealth
import net.alummahnow.core.bridge.admin.AdminJobs
import net.alummahnow.core.bridge.admin.AdminLive
import net.alummahnow.core.bridge.admin.AdminMeter
import net.alummahnow.core.bridge.admin.AdminNewsletter
import net.alummahnow.core.bridge.admin.AdminPart.Ok
import net.alummahnow.core.bridge.admin.AdminPipeline
import net.alummahnow.core.bridge.admin.AdminPlayback
import net.alummahnow.core.bridge.admin.AdminShare
import net.alummahnow.core.bridge.admin.AdminSite
import net.alummahnow.core.bridge.admin.AdminSitePart
import net.alummahnow.core.bridge.admin.AdminStream
import net.alummahnow.core.bridge.admin.AdminTopVideo
import net.alummahnow.core.bridge.admin.AdminUsers
import net.alummahnow.core.bridge.admin.AdminViews
import net.alummahnow.core.bridge.admin.AdminVisits
import net.alummahnow.core.bridge.admin.AdminWaiting
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.core.bridge.admin.AdminWidgetFigures
import net.alummahnow.core.bridge.admin.AdminWidgetSession
import net.alummahnow.core.bridge.admin.AdminWidgetSnapshot
import net.alummahnow.design.format.aunString

/** Example numbers for the picker and the Widgets page: nobody's, and plainly so. */
object AdminWidgetSample {
    fun snapshot(res: Resources, now: Instant): AdminWidgetSnapshot {
        val figures = figures(res, now)
        return AdminWidgetSnapshot(
            session = AdminWidgetSession.SIGNED_IN,
            readings = PERIODS.associateWith { AdminWidgetFigures(AdminFigurePart.entries.toSet(), figures) }
        )
    }

    private fun figures(res: Resources, now: Instant): AdminFigures {
        fun ago(hours: Long) = now.minus(Duration.ofHours(hours))
        val visits = days(2_000.0)
        val views = days(8_000.0)
        val spent = AdminDays(List(DAYS) { 10.0 + it % 4 })
        return AdminFigures(
            asOf = now,
            waiting = Ok(
                listOf(
                    AdminWaiting(AdminWaitingKind.REPORTS, 2, ago(50), overdue = 1),
                    AdminWaiting(AdminWaitingKind.REVIEWS, 4, ago(20)),
                    AdminWaiting(AdminWaitingKind.CONTACT, 3, ago(9)),
                    AdminWaiting(AdminWaitingKind.SIGNALS, 1, ago(2))
                )
            ),
            site = Ok(
                AdminSite(
                    List(PARTS) {
                        AdminSitePart(
                            "$it",
                            res.aunString(R.string.admin_widget_sample_part, it + 1),
                            AdminHealth.OPERATIONAL,
                            40L + it * 10
                        )
                    },
                    0.9995,
                    List(QUARTER) { if (it == 52) 0.96 else 1.0 }
                )
            ),
            costs = Ok(costs(spent)),
            visits = Ok(AdminVisits(visits, shares(visits.last(MONTH).total, "search" to 0.5, "direct" to 0.3, "social" to 0.2))),
            views = Ok(
                AdminViews(
                    views,
                    List(4) {
                        AdminTopVideo(
                            "$it",
                            res.aunString(R.string.admin_widget_sample_video, it + 1),
                            40_000L / (it + 1),
                            0.2 - it * 0.1
                        )
                    }
                )
            ),
            users = Ok(AdminUsers(10_000, days(40.0), creators = 200, withoutTier = 5)),
            playback = Ok(AdminPlayback(days(6_000.0), days(20.0), 3.6e7, 1.2, 1.4, 0.004, 50)),
            content = Ok(AdminContent(5_000, 2_000, 200, days(25.0), 20_000_000_000_000)),
            newsletter = Ok(AdminNewsletter(3_000, 1_800, 1_200, days(12.0), ago(72))),
            live = Ok(live(res, now)),
            jobs = Ok(jobs())
        )
    }

    private fun live(res: Resources, now: Instant) = AdminLive(
        listOf(
            AdminStream("1", res.aunString(R.string.admin_widget_sample_stream, 1), now.minus(Duration.ofHours(2)), 900, 1_200),
            AdminStream("2", res.aunString(R.string.admin_widget_sample_stream, 2), now.minus(Duration.ofHours(1)), 300, 350)
        ),
        listOf(AdminStream("3", res.aunString(R.string.admin_widget_sample_stream, 3), now.plus(Duration.ofHours(26)))),
        emptyList()
    )

    private fun jobs() = AdminJobs(
        running = 3,
        queued = 20,
        waiting = 2,
        failed = 0,
        doneByHour = List(24) { (30 + 20 * sin(it / 24.0 * 2 * PI)).roundToInt().toDouble() },
        failedByHour = List(24) { 0.0 },
        pipelines = listOf(AdminPipeline("media", 2, 12, 0), AdminPipeline("captions", 1, 8, 0))
    )

    private fun costs(spent: AdminDays) = AdminCosts(
        days = spent,
        monthToDate = spent.last(20).total,
        projected = 350.0,
        budget = 500.0,
        vendors = shares(spent.last(20).total, "cloudflare" to 0.6, "bunny" to 0.3, "fixed" to 0.1),
        meters = listOf(
            AdminMeter("workers_requests", 8e6, 1e7),
            AdminMeter("queues_operations", 6e5, 1e6),
            AdminMeter("do_requests", 4e5, 1e6),
            AdminMeter("kv_writes", 2e5, 1e6)
        )
    )

    /** Half a year of days around [usual], a little more each month, with a weekly wave. */
    private fun days(usual: Double) = AdminDays(
        List(DAYS) { (usual * (0.8 + 0.3 * it / DAYS + 0.12 * sin(it / 7.0 * 2 * PI))).roundToInt().toDouble() }
    )

    private fun shares(total: Double, vararg parts: Pair<String, Double>) = parts.map { AdminShare(it.first, it.second * total) }

    private const val DAYS = 181
    private const val QUARTER = 90
    private const val MONTH = 30
    private const val PARTS = 8
}
