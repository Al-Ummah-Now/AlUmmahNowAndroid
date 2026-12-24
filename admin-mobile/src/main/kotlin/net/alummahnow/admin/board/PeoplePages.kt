package net.alummahnow.admin.board

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminAccountAction
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminFound
import net.alummahnow.core.bridge.admin.AdminPerson
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel

/** Finds a person or a channel. */
@Composable
internal fun PeoplePage(state: BoardState) {
    val people = state.people
    val isChannels = state.showsChannels
    val text = state.search.trim()
    LaunchedEffect(state, text, isChannels) {
        if (people.hasFound(text, isChannels)) return@LaunchedEffect
        // Not a request for every letter.
        if (text.isNotEmpty()) delay(TYPING_MS)
        people.find(text, isChannels)
    }
    val retry = { state.launch { people.find(text, isChannels) } }
    Column(Modifier.testTag("page-people")) {
        ChipRow(listOf(false, true), isChannels, { state.showsChannels = it }) {
            if (it) "channels" to stringResource(R.string.board_channels_title) else "people" to stringResource(R.string.board_people_title)
        }
        CardGrid(onRefresh = { people.find(text, isChannels) }) {
            item(span = StaggeredGridItemSpan.FullLine) { SearchBox(state) }
            if (isChannels) {
                fetched(people.channels, retry) { found -> found(found, text, Icons.Outlined.Tv) { ChannelRow(state, it) } }
            } else {
                fetched(people.people, retry) { found -> found(found, text, Icons.Outlined.Group) { PersonRow(state, it) } }
            }
        }
    }
}

@Composable
private fun SearchBox(state: BoardState) {
    OutlinedTextField(
        state.search,
        { state.search = it },
        Modifier.fillMaxWidth().testTag("people-search"),
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (state.search.isNotEmpty()) {
                IconButton({ state.search = "" }) {
                    Icon(Icons.Outlined.Cancel, contentDescription = stringResource(R.string.board_search_clear))
                }
            }
        },
        placeholder = {
            Text(stringResource(if (state.showsChannels) R.string.board_channels_search else R.string.board_people_search))
        }
    )
}

private fun <T> LazyStaggeredGridScope.found(found: AdminFound<T>, text: String, icon: ImageVector, row: @Composable (T) -> Unit) {
    if (found.items.isEmpty()) {
        item {
            NothingCard(
                Icons.Outlined.Search,
                stringResource(R.string.board_people_none),
                stringResource(R.string.board_people_none_message)
            )
        }
        return
    }
    item(span = StaggeredGridItemSpan.FullLine) {
        BoardCard(stringResource(if (text.isEmpty()) R.string.board_people_newest else R.string.board_people_found), icon) {
            DividedRows(found.items, row)
        }
    }
    if (found.total > found.items.size) {
        item(span = StaggeredGridItemSpan.FullLine) {
            val shown = numberLabel(found.items.size.toLong())
            MoreLine(aunString(R.string.board_people_more, shown, numberLabel(found.total.toLong())), "people-more")
        }
    }
}

@Composable
private fun PersonRow(state: BoardState, person: AdminPerson) {
    BoardRow(
        title = person.name,
        detail = joinMeta(person.tier, person.email),
        onClick = { state.show(BoardPage.Person(person.id)) },
        modifier = Modifier.testTag("person-${person.id}")
    ) { if (person.isBanned) Tag(stringResource(R.string.board_person_banned), bad) }
}

@Composable
private fun ChannelRow(state: BoardState, channel: AdminChannel) {
    BoardRow(
        title = channel.name,
        detail = joinMeta(
            if (channel.isVerified) stringResource(R.string.board_channel_verified) else null,
            aunString(R.string.board_channel_subscribers, compactCount(channel.subscribers))
        ),
        onClick = { state.show(BoardPage.Channel(channel.id)) },
        modifier = Modifier.testTag("channel-${channel.id}")
    ) {
        if (channel.isSuspended) {
            Tag(stringResource(R.string.board_channel_suspended), bad)
        } else if (channel.openReports > 0) {
            CountPill(channel.openReports, alert = true)
        }
    }
}

/** An account and what an admin may do with it; each asks first. */
@Composable
internal fun PersonPage(state: BoardState, id: String) {
    val people = state.people
    val source = people.person(id)
    var ask by remember { mutableStateOf<AccountAsk?>(null) }
    LaunchedEffect(state, id) { people.loadPerson(id) }
    CardGrid(Modifier.testTag("page-person"), onRefresh = { people.loadPerson(id) }) {
        if (source.failure == AdminFailure.MISSING) {
            item { GoneCard(R.string.board_person_gone, R.string.board_person_gone_message) }
        } else {
            fetched(source, onRetry = { state.launch { people.loadPerson(id) } }) { person ->
                person(state, person) { ask = AccountAsk(it, AccountTarget(person), person.tierId) }
            }
        }
    }
    ask?.let { AccountSheet(state, it) { ask = null } }
}

private fun LazyStaggeredGridScope.person(state: BoardState, person: AdminPerson, onAct: (AdminAccountAction) -> Unit) {
    item {
        val banned = if (person.isBanned) stringResource(R.string.board_person_banned) else null
        PageHead(
            person.name,
            person.handle?.let { isolate("@$it") }.orEmpty(),
            joinMeta(banned, person.whole?.banReason),
            alert = person.isBanned
        )
    }
    item { PersonFacts(person) }
    val channels = person.whole?.channels.orEmpty()
    if (channels.isNotEmpty()) {
        item {
            BoardCard(stringResource(R.string.board_person_channels), Icons.Outlined.Tv) {
                DividedRows(channels) { ChannelRow(state, it) }
            }
        }
    }
    item { Actions(state.people.actions(person), onAct) }
}

@Composable
private fun PersonFacts(person: AdminPerson) {
    BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
        person.email?.let { FactLine(stringResource(R.string.board_person_email), it) }
        FactLine(stringResource(R.string.board_person_tier), person.tier ?: stringResource(R.string.board_person_no_tier))
        person.joined?.let { FactLine(stringResource(R.string.board_person_joined), day(it, ZoneOffset.UTC)) }
        person.whole?.let {
            FactLine(stringResource(R.string.board_person_videos), numberLabel(it.videos.toLong()))
            FactLine(stringResource(R.string.board_person_comments), numberLabel(it.comments.toLong()))
        }
        FactLine(
            stringResource(R.string.board_person_warnings),
            numberLabel(person.warnings.toLong()),
            alert = person.warnings > 0
        )
    }
}

/** What can be done here; each asks first ([AccountSheet]). */
@Composable
private fun Actions(actions: List<AdminAccountAction>, onAct: (AdminAccountAction) -> Unit) {
    BoardCard(stringResource(R.string.board_actions), Icons.Outlined.TaskAlt) {
        DividedRows(actions) { action ->
            BoardRow(
                stringResource(action.words.name),
                detail = stringResource(action.words.about),
                onClick = { onAct(action) },
                modifier = Modifier.testTag("act-${action.name.lowercase()}")
            )
        }
    }
}

/** A channel: its numbers, whose it is, what people reported and what an admin may do with it. */
@Composable
internal fun ChannelPage(state: BoardState, id: String) {
    val people = state.people
    val source = people.channel(id)
    var ask by remember { mutableStateOf<AccountAsk?>(null) }
    LaunchedEffect(state, id) { people.loadChannel(id) }
    CardGrid(Modifier.testTag("page-channel"), onRefresh = { people.loadChannel(id) }) {
        if (source.failure == AdminFailure.MISSING) {
            item { GoneCard(R.string.board_channel_gone, R.string.board_channel_gone_message) }
        } else {
            fetched(source, onRetry = { state.launch { people.loadChannel(id) } }) { channel ->
                channel(state, channel) { ask = AccountAsk(it, AccountTarget(channel)) }
            }
        }
    }
    ask?.let { AccountSheet(state, it) { ask = null } }
}

private fun LazyStaggeredGridScope.channel(state: BoardState, channel: AdminChannel, onAct: (AdminAccountAction) -> Unit) {
    item { ChannelHead(channel) }
    item {
        BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
            FactLine(stringResource(R.string.board_channel_subscribers_name), numberLabel(channel.subscribers))
            FactLine(stringResource(R.string.board_channel_views), numberLabel(channel.views))
            channel.videos?.let { FactLine(stringResource(R.string.board_person_videos), numberLabel(it.toLong())) }
            channel.created?.let { FactLine(stringResource(R.string.board_channel_created), day(it, ZoneOffset.UTC)) }
        }
    }
    if (channel.openReports > 0 && Kind.REPORTS in state.access.kinds) {
        item {
            BoardCard(stringResource(R.string.board_channel_reports), Icons.Outlined.Flag) {
                BoardRow(
                    LocalResources.current.counted(R.plurals.board_reports, channel.openReports),
                    alert = true,
                    onClick = { state.open(AdminWaitingKind.REPORTS) }
                )
            }
        }
    }
    channel.owner?.let { owner ->
        item {
            BoardCard(stringResource(R.string.board_channel_owner), Icons.Outlined.Person) {
                BoardRow(owner.name, detail = owner.email, onClick = { state.show(BoardPage.Person(owner.id)) })
            }
        }
    }
    val actions = state.people.actions(channel)
    if (actions.isNotEmpty()) item { Actions(actions, onAct) }
}

@Composable
private fun ChannelHead(channel: AdminChannel) {
    PageHead(
        channel.name,
        channel.handle?.let { isolate("@$it") }.orEmpty(),
        joinMeta(
            if (channel.isSuspended) stringResource(R.string.board_channel_suspended) else null,
            channel.suspensionReason?.takeIf { channel.isSuspended },
            if (channel.isVerified) stringResource(R.string.board_channel_verified) else null,
            if (channel.isPrivate) stringResource(R.string.board_channel_private) else null
        ),
        alert = channel.isSuspended
    )
}

private const val TYPING_MS = 350L
