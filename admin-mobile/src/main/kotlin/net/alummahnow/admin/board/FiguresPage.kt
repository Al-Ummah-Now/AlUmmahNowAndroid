package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Numbers
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.ZoneOffset
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminCosts
import net.alummahnow.core.bridge.admin.AdminDays
import net.alummahnow.core.bridge.admin.AdminFigure
import net.alummahnow.core.bridge.admin.AdminFigures
import net.alummahnow.core.bridge.admin.AdminPlayback
import net.alummahnow.core.bridge.admin.AdminShare
import net.alummahnow.core.bridge.admin.AdminTopVideo
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.brandText
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel
import net.alummahnow.design.format.percentLabel
import net.alummahnow.design.format.watchTimeLabel

/** Costs and analytics in detail: one kind of figures at a time, for 7, 30 or 90 days. */
@Composable
internal fun FiguresPage(state: BoardState) {
    LaunchedEffect(state, state.figure, state.figureDays) { state.loadFigures() }
    Column(Modifier.testTag("page-figures")) {
        ChipRow(state.access.figures, state.figure, state::choose) { it.name.lowercase() to stringResource(it.label) }
        CardGrid(onRefresh = { state.loadFigures() }) {
            fetched(state.figures, onRetry = { state.launch { state.loadFigures() } }) { page(state, it) }
        }
    }
}

private fun LazyStaggeredGridScope.page(state: BoardState, figures: AdminFigures) {
    when (state.figure) {
        AdminFigure.COSTS -> part(figures.costs) { costs(it) }
        AdminFigure.VISITS -> part(figures.visits) { visits ->
            trend(state, R.string.board_trend_visits, visits.visits)
            shares(state, R.string.board_visits_sources, Icons.Outlined.Public, visits.sources) { sourceName(it) }
            shares(state, R.string.board_visits_landing, Icons.AutoMirrored.Outlined.Article, visits.landing) {
                stringResource(BoardCodes.LANDING.name(it) ?: R.string.board_landing_other)
            }
            shares(state, R.string.board_visits_devices, Icons.Outlined.Devices, visits.devices) {
                LocalResources.current.word(BoardCodes.DEVICE, it)
            }
        }
        AdminFigure.VIEWS -> part(figures.views) { views ->
            trend(state, R.string.board_trend_views, views.views)
            if (views.top.isNotEmpty()) item { TopVideos(views.top) }
        }
        AdminFigure.USERS -> part(figures.users) { users ->
            trend(state, R.string.board_trend_users, users.joined)
            facts {
                FactLine(stringResource(R.string.board_users_total), numberLabel(users.total))
                FactLine(stringResource(R.string.board_users_creators), known(users.creators) { numberLabel(it) })
                FactLine(
                    stringResource(R.string.board_users_without_tier),
                    known(users.withoutTier) { numberLabel(it) },
                    alert = (users.withoutTier ?: 0) > 0
                )
            }
        }
        AdminFigure.PLAYBACK -> part(figures.playback) { playback ->
            trend(state, R.string.board_trend_playback, playback.plays)
            item { Quality(playback, state.period) }
            trend(state, R.string.board_trend_errors, playback.errors, moreIsWorse = true)
        }
        AdminFigure.CONTENT -> part(figures.content) { content ->
            trend(state, R.string.board_trend_content, content.added)
            facts {
                FactLine(stringResource(R.string.board_content_videos), numberLabel(content.videos))
                FactLine(stringResource(R.string.board_content_shorts), numberLabel(content.shorts))
                FactLine(stringResource(R.string.board_content_channels), numberLabel(content.channels))
                content.storageBytes?.let { FactLine(stringResource(R.string.board_content_storage), fileSizeLabel(it)) }
            }
        }
        AdminFigure.NEWSLETTER -> part(figures.newsletter) { letter ->
            trend(state, R.string.board_trend_newsletter, letter.joined)
            facts {
                FactLine(stringResource(R.string.board_newsletter_total), numberLabel(letter.total))
                FactLine(stringResource(R.string.board_newsletter_english), numberLabel(letter.english))
                FactLine(stringResource(R.string.board_newsletter_arabic), numberLabel(letter.arabic))
                FactLine(
                    stringResource(R.string.board_newsletter_sent),
                    letter.lastSentAt?.let { ago(it, figures.asOf) } ?: stringResource(R.string.board_never)
                )
            }
        }
    }
}

/** A figure the server may not know. */
@Composable
private fun <T : Any> known(value: T?, text: @Composable (T) -> String): String =
    if (value == null) stringResource(R.string.board_state_unknown) else text(value)

private fun LazyStaggeredGridScope.costs(costs: AdminCosts) {
    item { CostCard(costs) }
    item {
        BoardCard(stringResource(R.string.board_costs_vendors), Icons.Outlined.CreditCard) {
            val res = LocalResources.current
            costs.vendors.forEach { vendor ->
                ShareLine(res.word(BoardCodes.VENDOR, vendor.id), money(vendor.amount), share(vendor.amount, costs.monthToDate))
            }
        }
    }
    if (costs.meters.isNotEmpty()) {
        item {
            BoardCard(stringResource(R.string.board_costs_meters), Icons.Outlined.Speed) {
                val res = LocalResources.current
                costs.meters.sortedByDescending { share(it.used, it.included) }.forEach { meter ->
                    val used = aunString(
                        R.string.board_meter_of,
                        compactCount(meter.used.toLong()),
                        compactCount(meter.included.toLong())
                    )
                    ShareLine(res.word(BoardCodes.METER, meter.id), used, share(meter.used, meter.included))
                }
            }
        }
    }
    item { Text(stringResource(R.string.board_costs_estimate), style = MaterialTheme.typography.bodySmall, color = muted) }
}

private fun LazyStaggeredGridScope.trend(state: BoardState, title: Int, days: AdminDays, moreIsWorse: Boolean = false) =
    item { TrendCard(state, title, days, moreIsWorse) }

private fun LazyStaggeredGridScope.facts(lines: @Composable () -> Unit) =
    item { BoardCard(stringResource(R.string.board_facts_now), Icons.Outlined.Numbers) { lines() } }

/** Nothing of nothing is nothing, not an error. */
private fun share(part: Double, whole: Double): Double = if (whole > 0) part / whole else 0.0

private fun LazyStaggeredGridScope.shares(
    state: BoardState,
    title: Int,
    icon: ImageVector,
    shares: List<AdminShare>,
    name: @Composable (String) -> String
) {
    if (shares.isEmpty()) return
    item {
        val total = shares.sumOf { it.amount }
        BoardCard(stringResource(title), icon) {
            Text(
                aunString(R.string.board_last_days, numberLabel(state.period.toLong())),
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
            shares.sortedByDescending { it.amount }.forEach { share ->
                val value = joinMeta(compactCount(share.amount.toLong()), percentLabel(share(share.amount, total)))
                ShareLine(name(share.id), value, share(share.amount, total))
            }
        }
    }
}

@Composable
private fun TopVideos(videos: List<AdminTopVideo>) {
    BoardCard(stringResource(R.string.board_views_top), Icons.Outlined.PlayCircle) {
        DividedRows(videos) { video ->
            BoardRow(video.title) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(compactCount(video.views), style = MaterialTheme.typography.titleSmall)
                    if (video.change == null) {
                        Text(stringResource(R.string.board_new), style = MaterialTheme.typography.bodySmall, color = gold)
                    } else {
                        ChangeMark(video.change)
                    }
                }
            }
        }
    }
}

@Composable
private fun Quality(playback: AdminPlayback, period: Int) {
    BoardCard(stringResource(R.string.board_playback_quality), Icons.Outlined.Speed) {
        FactLine(stringResource(R.string.board_playback_watched), LocalResources.current.watchTimeLabel(playback.watchSeconds))
        FactLine(stringResource(R.string.board_playback_start), seconds(playback.startSeconds))
        FactLine(aunString(R.string.board_playback_start_before, numberLabel(period.toLong())), seconds(playback.startSecondsBefore))
        FactLine(
            stringResource(R.string.board_playback_buffering),
            known(playback.buffering) { AunFormat.percent(it, currentLocale(), maxFraction = 2) }
        )
        FactLine(stringResource(R.string.board_playback_never_started), numberLabel(playback.neverStarted))
    }
}

@Composable
private fun seconds(value: Double?): String =
    known(value) { aunString(R.string.board_seconds, AunFormat.number(it, currentLocale(), minFraction = 1)) }

/** A period's total, how it compares, and its days with the first and last one written under them. */
@Composable
private fun TrendCard(state: BoardState, title: Int, days: AdminDays, moreIsWorse: Boolean) {
    val shown = days.last(state.period)
    BoardCard(stringResource(title), Icons.Outlined.QueryStats) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            PERIODS.forEachIndexed { index, period ->
                SegmentedButton(
                    selected = state.period == period,
                    onClick = { state.period = period },
                    shape = SegmentedButtonDefaults.itemShape(index, PERIODS.size),
                    icon = {},
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("period-$period")
                ) { Text(aunPlural(R.plurals.board_days, period, numberLabel(period.toLong())), maxLines = 1) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            BigFigure(compactCount(shown.total.toLong()), aunString(R.string.board_last_days, numberLabel(state.period.toLong())))
            BigFigure(compactCount(days.today.toLong()), stringResource(R.string.board_today), small = true)
        }
        ChangeMark(days.change(state.period), moreIsWorse)
        Bars(shown.counts, Modifier.height(96.dp))
        val today = (state.figures.value?.asOf ?: state.now).atZone(ZoneOffset.UTC).toLocalDate()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(today.minusDays(shown.counts.size - 1L), today).forEach {
                Text(AunFormat.dayMonth(it, currentLocale()), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

@Composable
private fun sourceName(id: String): String = when (id) {
    "search" -> stringResource(R.string.board_source_search)
    "social" -> stringResource(R.string.board_source_social)
    "direct" -> stringResource(R.string.board_source_direct)
    "platform" -> aunString(R.string.board_source_platform, brandText().name)
    "ai" -> stringResource(R.string.board_source_ai)
    else -> stringResource(R.string.board_source_site)
}

private const val WEEK = 7
internal const val MONTH = 30
private const val QUARTER = 90
private val PERIODS = listOf(WEEK, MONTH, QUARTER)
