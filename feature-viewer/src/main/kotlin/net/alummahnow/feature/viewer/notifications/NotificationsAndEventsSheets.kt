package net.alummahnow.feature.viewer.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.notifications.CalendarEvent
import net.alummahnow.core.bridge.notifications.EventsFilter
import net.alummahnow.core.bridge.notifications.EventsRepository
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.notifications.NotificationMenuOpenMode
import net.alummahnow.core.bridge.notifications.NotificationQuietHours
import net.alummahnow.core.bridge.notifications.NotificationSettings
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.PrayerQuietWindow
import net.alummahnow.core.bridge.notifications.QuietHoursPatch
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.LanternLoader
import net.alummahnow.design.format.AunFormat
import net.alummahnow.design.format.NotificationTexts
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.minuteOfDayLabel
import net.alummahnow.design.theme.FanousTokens

/** Loading → content or a retryable error; an error never reads as "nothing here". */
internal sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>
    data class Failed(val network: Boolean) : Loadable<Nothing>
    data class Ready<T>(val value: T) : Loadable<T>
}

private fun failure(error: Throwable): Loadable.Failed = Loadable.Failed(network = error is CoreError.Network)

internal data class InboxState(val items: List<NotificationEntry>, val nextCursor: String?, val loadingMore: Boolean = false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsSheet(
    repository: NotificationsRepository,
    quietHoursEnabled: Boolean,
    onBadgeChange: (Int) -> Unit,
    onOpenAction: (path: String, key: String) -> Unit,
    onDismiss: () -> Unit,
    /** Prayer windows this device computed (Epic 21.1). Empty until the calculator exists: the switch stays hidden. */
    localPrayerWindows: List<PrayerQuietWindow> = emptyList()
) {
    val scope = rememberCoroutineScope()
    var inbox by remember { mutableStateOf<Loadable<InboxState>>(Loadable.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var choices by remember(repository) { mutableStateOf<NotificationSettings?>(null) }
    LaunchedEffect(repository) { choices = readNotificationSettings(repository) }

    LaunchedEffect(repository, attempt) {
        inbox = Loadable.Loading
        inbox = runCatching {
            val page = repository.list()
            val badge = if (page.items.isNotEmpty()) repository.markSeen(page.items.map { it.id }) else page.badge
            onBadgeChange(badge.visibleCount)
            InboxState(page.items.afterMenuOpened(badge.menuOpen), page.nextCursor)
        }.fold({ Loadable.Ready(it) }, ::failure)
    }

    fun loadMore(current: InboxState) {
        val cursor = current.nextCursor ?: return
        inbox = Loadable.Ready(current.copy(loadingMore = true))
        scope.launch {
            inbox = runCatching {
                val page = repository.list(cursor = cursor)
                val unread = page.items.filter { it.isUnread }
                val added = if (page.badge.menuOpen == NotificationMenuOpenMode.READ && unread.isNotEmpty()) {
                    val badge = repository.markSeen(unread.map { it.id })
                    onBadgeChange(badge.visibleCount)
                    page.items.afterMenuOpened(badge.menuOpen)
                } else {
                    page.items
                }
                InboxState((current.items + added).distinctBy { it.id }, page.nextCursor)
            }.fold(
                { Loadable.Ready(it) },
                { Loadable.Ready(current.copy(loadingMore = false)) }
            )
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            item(key = "header") {
                val ready = (inbox as? Loadable.Ready)?.value
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(DesignR.string.aun_notifications),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() }
                    )
                    if (ready != null && ready.items.any { it.isUnread }) {
                        TextButton(onClick = {
                            scope.launch {
                                runCatching { repository.markAllRead() }.onSuccess { badge ->
                                    onBadgeChange(badge.visibleCount)
                                    inbox = Loadable.Ready(ready.copy(items = ready.items.map { it.copy(isUnread = false) }))
                                }
                            }
                        }) {
                            Text(stringResource(DesignR.string.aun_notifications_mark_all_read))
                        }
                    }
                }
            }
            when (val state = inbox) {
                Loadable.Loading -> item(key = "loading") { SheetLoading() }
                is Loadable.Failed -> item(key = "error") { SheetError(state) { attempt += 1 } }
                is Loadable.Ready -> {
                    if (state.value.items.isEmpty()) {
                        item(key = "empty") { SheetMessage(stringResource(DesignR.string.aun_notifications_empty)) }
                    } else {
                        items(state.value.items, key = { it.id }) { entry ->
                            NotificationRow(entry, onOpen = entry.actionUrl?.let { url -> { onOpenAction(url, entry.notificationKey) } })
                        }
                        if (state.value.nextCursor != null) {
                            item(key = "more") {
                                TextButton(onClick = { loadMore(state.value) }, enabled = !state.value.loadingMore) {
                                    Text(stringResource(DesignR.string.aun_notifications_load_more))
                                }
                            }
                        }
                    }
                }
            }
            choices?.takeIf { it.offers(NotificationSettings.COLLABORATIONS) }?.let { current ->
                item(key = "settings") { CollaborationNoticesSetting(repository, current) { choices = it } }
            }
            if (quietHoursEnabled) {
                item(key = "divider") { HorizontalDivider() }
                item(key = "quiet-hours") { QuietHoursLoader(repository, localPrayerWindows) }
            }
        }
    }
}

private fun List<NotificationEntry>.afterMenuOpened(mode: NotificationMenuOpenMode): List<NotificationEntry> =
    if (mode == NotificationMenuOpenMode.READ) map { it.copy(isUnread = false) } else this

@Composable
private fun NotificationRow(entry: NotificationEntry, onOpen: (() -> Unit)?) {
    val locale = currentLocale()
    val unreadLabel = stringResource(DesignR.string.aun_notifications_unread)
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("notification-${entry.id}")
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
            .padding(vertical = FanousTokens.Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)
    ) {
        Box(Modifier.size(8.dp)) {
            if (entry.isUnread) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .semantics { contentDescription = unreadLabel }
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(notificationTitle(entry), style = MaterialTheme.typography.bodyLarge)
            if (entry.createdAtMs > 0) {
                Text(
                    AunFormat.dateTime(Instant.ofEpochMilli(entry.createdAtMs).atZone(ZoneId.systemDefault()), locale),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SheetLoading() {
    Box(Modifier.fillMaxWidth().padding(FanousTokens.Spacing.lg), contentAlignment = Alignment.Center) { LanternLoader() }
}

@Composable
private fun SheetMessage(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SheetError(state: Loadable.Failed, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs), modifier = Modifier.testTag("sheet-error")) {
        SheetMessage(stringResource(if (state.network) DesignR.string.aun_error_network else DesignR.string.aun_error_generic))
        TextButton(onClick = onRetry) { Text(stringResource(DesignR.string.aun_retry)) }
    }
}

@Composable
internal fun msgOrFallback(key: String, msgRes: Int, vararg args: String): String =
    if (args.all { it.isNotBlank() }) {
        aunString(msgRes, *args.map { isolate(it) }.toTypedArray())
    } else {
        stringResource(NotificationTexts.resFor(key))
    }

/** Inbox text for every server key, in the reader's language. Names are isolated so Latin text can't reorder Arabic. */
@Composable
internal fun notificationTitle(item: NotificationEntry): String {
    val lang = currentLocale().language
    val key = item.notificationKey
    val video = item.param("videoTitle", lang)
    val stream = item.param("streamTitle", lang).ifBlank { video }
    val channel = item.param("channelName", lang).ifBlank { item.param("channel", lang) }
    val tier = item.param("tier", lang)
    return when (key) {
        "newVideo" -> msgOrFallback(key, DesignR.string.aun_notif_new_video_msg, channel, video)
        "liveStarted" -> msgOrFallback(key, DesignR.string.aun_notif_live_started_msg, channel, stream)
        "commentReply" -> msgOrFallback(key, DesignR.string.aun_notif_comment_reply_msg, item.param("actorName", lang))
        "newComment" -> msgOrFallback(key, DesignR.string.aun_notif_new_comment_msg, video)
        "postCommentHeld" -> msgOrFallback(key, DesignR.string.aun_notif_post_comment_held_msg, channel)
        "videoCommentHeld" -> msgOrFallback(key, DesignR.string.aun_notif_video_comment_held_msg, video)
        "commentEditHeld" -> msgOrFallback(key, DesignR.string.aun_notif_comment_edit_held_msg, channel)
        "newSubscriber" -> msgOrFallback(key, DesignR.string.aun_notif_new_subscriber_msg, channel)
        "uploadReady" -> msgOrFallback(key, DesignR.string.aun_notif_upload_ready_msg, video)
        "uploadFailed" -> msgOrFallback(key, DesignR.string.aun_notif_upload_failed_msg, video)
        "reviewApproved" -> msgOrFallback(key, DesignR.string.aun_notif_review_approved_msg, video)
        "reviewRejected" -> msgOrFallback(key, DesignR.string.aun_notif_review_rejected_msg, video)
        "reviewNeeded" -> msgOrFallback(key, DesignR.string.aun_notif_review_needed_msg, video)
        "channelInviteReceived" -> msgOrFallback(key, DesignR.string.aun_notif_channel_invite_msg, item.param("inviter", lang), channel)
        "channelInviteAccepted" -> msgOrFallback(
            key,
            DesignR.string.aun_notif_channel_invite_accepted_msg,
            item.param("member", lang),
            channel
        )
        "tierRequestApproved" -> msgOrFallback(key, DesignR.string.aun_notif_tier_approved_msg, tier)
        "tierRequestDeclined" -> msgOrFallback(key, DesignR.string.aun_notif_tier_declined_msg, tier)
        "tierRequestReceived" -> msgOrFallback(key, DesignR.string.aun_notif_tier_received_msg, tier)
        else -> collaborationNotice(item) ?: stringResource(NotificationTexts.resFor(key))
    }
}

/** Quiet hours render only after a successful read; a failed write puts the switch back and says so. */
@Composable
private fun QuietHoursLoader(repository: NotificationsRepository, localPrayerWindows: List<PrayerQuietWindow>) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Loadable<NotificationQuietHours>>(Loadable.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    var saveFailed by remember { mutableStateOf(false) }
    LaunchedEffect(repository, attempt) {
        state = Loadable.Loading
        state = runCatching { repository.quietHours() }.fold({ Loadable.Ready(it) }, ::failure)
    }
    when (val s = state) {
        Loadable.Loading -> SheetLoading()
        is Loadable.Failed -> SheetError(s) { attempt += 1 }
        is Loadable.Ready -> QuietHoursSection(
            quietHours = s.value,
            showPrayer = localPrayerWindows.isNotEmpty(),
            saveFailed = saveFailed,
            onUpdate = { next, patch ->
                val previous = s.value
                state = Loadable.Ready(next)
                saveFailed = false
                scope.launch {
                    runCatching { repository.updateQuietHours(patch) }
                        .onSuccess { state = Loadable.Ready(it) }
                        .onFailure {
                            state = Loadable.Ready(previous)
                            saveFailed = true
                        }
                }
            }
        )
    }
}

/** The change for the daily switch; turning it on also stores this device's time zone (E22-D6). */
fun quietHoursToggle(
    current: NotificationQuietHours,
    enabled: Boolean,
    deviceZone: String
): Pair<NotificationQuietHours, QuietHoursPatch> {
    val zone = if (enabled && current.timezone != deviceZone) deviceZone else null
    return current.copy(enabled = enabled, timezone = zone ?: current.timezone) to QuietHoursPatch(enabled = enabled, timezone = zone)
}

@Composable
private fun QuietHoursSection(
    quietHours: NotificationQuietHours,
    showPrayer: Boolean,
    saveFailed: Boolean,
    onUpdate: (NotificationQuietHours, QuietHoursPatch) -> Unit
) {
    var editing by remember { mutableStateOf<Boolean?>(null) } // true = start, false = end
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm), modifier = Modifier.testTag("quiet-hours")) {
        Text(
            stringResource(DesignR.string.aun_quiet_hours),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() }
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(DesignR.string.aun_quiet_hours_daily), style = MaterialTheme.typography.bodyLarge)
                Text(
                    aunString(
                        DesignR.string.aun_quiet_hours_window,
                        isolate(minuteOfDayLabel(quietHours.startMinute)),
                        isolate(minuteOfDayLabel(quietHours.endMinute)),
                        isolate(quietHours.timezone)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = quietHours.enabled,
                onCheckedChange = { on ->
                    val (next, patch) = quietHoursToggle(quietHours, on, ZoneId.systemDefault().id)
                    onUpdate(next, patch)
                },
                modifier = Modifier.testTag("quiet-hours-switch")
            )
        }
        if (quietHours.enabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm)) {
                TextButton(onClick = { editing = true }) {
                    Text(joinMeta(stringResource(DesignR.string.aun_quiet_hours_start), minuteOfDayLabel(quietHours.startMinute)))
                }
                TextButton(onClick = { editing = false }) {
                    Text(joinMeta(stringResource(DesignR.string.aun_quiet_hours_end), minuteOfDayLabel(quietHours.endMinute)))
                }
            }
        }
        // E22-D6: only while this device itself supplies prayer windows; never from another device's saved ones.
        if (showPrayer) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(DesignR.string.aun_quiet_hours_prayer),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = quietHours.prayerQuietEnabled,
                    onCheckedChange = { onUpdate(quietHours.copy(prayerQuietEnabled = it), QuietHoursPatch(prayerQuietEnabled = it)) }
                )
            }
        }
        if (saveFailed) {
            Text(
                stringResource(DesignR.string.aun_quiet_hours_save_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Text(
            stringResource(DesignR.string.aun_quiet_hours_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    editing?.let { isStart ->
        val minute = if (isStart) quietHours.startMinute else quietHours.endMinute
        QuietTimeDialog(
            initialMinute = minute,
            onConfirm = { picked ->
                editing = null
                val other = if (isStart) quietHours.endMinute else quietHours.startMinute
                if (picked != other && picked != minute) {
                    if (isStart) {
                        onUpdate(quietHours.copy(startMinute = picked), QuietHoursPatch(startMinute = picked))
                    } else {
                        onUpdate(quietHours.copy(endMinute = picked), QuietHoursPatch(endMinute = picked))
                    }
                }
            },
            onDismiss = { editing = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(initialMinute: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val picker =
        rememberTimePickerState(
            initialHour = initialMinute / MINUTES_PER_HOUR,
            initialMinute = initialMinute % MINUTES_PER_HOUR,
            is24Hour = true
        )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onConfirm(picker.hour * MINUTES_PER_HOUR + picker.minute)
            }) { Text(stringResource(DesignR.string.aun_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(DesignR.string.aun_cancel)) } },
        text = { TimePicker(state = picker) }
    )
}

private const val MINUTES_PER_HOUR = 60

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsCalendarSheet(
    repository: EventsRepository,
    onOpenEvent: (CalendarEvent) -> Unit,
    onDismiss: () -> Unit,
    onSearch: (() -> Unit)? = null
) {
    var filter by remember { mutableStateOf(EventsFilter.ALL) }
    var attempt by remember { mutableIntStateOf(0) }
    var events by remember { mutableStateOf<Loadable<List<CalendarEvent>>>(Loadable.Loading) }

    LaunchedEffect(repository, filter, attempt) {
        events = Loadable.Loading
        events = runCatching { repository.upcomingEvents(filter) }.fold({ Loadable.Ready(it) }, ::failure)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(vertical = FanousTokens.Spacing.md),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            item(key = "header") {
                Column(
                    Modifier.padding(horizontal = FanousTokens.Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(DesignR.string.aun_events),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f).semantics { heading() }
                        )
                        if (onSearch != null) {
                            IconButton(onClick = onSearch) {
                                Icon(Icons.Filled.Search, stringResource(net.alummahnow.feature.viewer.R.string.discovery_search))
                            }
                        }
                    }
                    Text(
                        stringResource(DesignR.string.aun_events_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item(key = "filters") {
                // Scrolls instead of clipping on narrow phones or large font sizes.
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm),
                    contentPadding = PaddingValues(horizontal = FanousTokens.Spacing.lg),
                    modifier = Modifier.testTag("events-filters")
                ) {
                    items(EventsFilter.entries, key = { it.name }) { option ->
                        FilterChip(
                            selected = filter == option,
                            onClick = { filter = option },
                            label = { Text(stringResource(filterLabel(option))) }
                        )
                    }
                }
            }
            when (val state = events) {
                Loadable.Loading -> item(key = "loading") { SheetLoading() }
                is Loadable.Failed -> item(key = "error") {
                    Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg)) { SheetError(state) { attempt += 1 } }
                }
                is Loadable.Ready -> if (state.value.isEmpty()) {
                    item(key = "empty") {
                        Box(Modifier.padding(horizontal = FanousTokens.Spacing.lg)) {
                            SheetMessage(stringResource(DesignR.string.aun_events_empty))
                        }
                    }
                } else {
                    items(state.value, key = { it.streamId }) { event -> EventRow(event, onOpenEvent) }
                }
            }
        }
    }
}

private fun filterLabel(filter: EventsFilter): Int = when (filter) {
    EventsFilter.ALL -> DesignR.string.aun_events_filter_all
    EventsFilter.LIVE -> DesignR.string.aun_events_filter_live
    EventsFilter.PREMIERE -> DesignR.string.aun_events_filter_premiere
    EventsFilter.HALQA -> DesignR.string.aun_events_filter_halqa
}

@Composable
private fun EventRow(event: CalendarEvent, onOpenEvent: (CalendarEvent) -> Unit) {
    val locale = currentLocale()
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onOpenEvent(event) }
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
    ) {
        Text(event.title, style = MaterialTheme.typography.titleMedium)
        Text(
            joinMeta(isolate(event.localizedChannelName(locale.language)), eventTimeLabel(event)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** "Live now", or the start in the device's time zone with its Hijri date; null when there is no schedule. */
@Composable
internal fun eventTimeLabel(event: CalendarEvent, zone: ZoneId = ZoneId.systemDefault()): String? {
    if (event.status == "live") return stringResource(DesignR.string.aun_events_live_now)
    val start = event.scheduledStartAt?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return null
    val locale = currentLocale()
    val local = start.atZone(zone)
    val hijri = aunString(DesignR.string.aun_events_hijri, AunFormat.hijriDate(local.toLocalDate(), locale))
    return AunFormat.joinMeta(listOf(AunFormat.dateTime(local, locale), hijri), locale)
}
