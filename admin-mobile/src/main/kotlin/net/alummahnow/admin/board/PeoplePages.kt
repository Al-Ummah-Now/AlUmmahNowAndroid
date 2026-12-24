package net.alummahnow.admin.board

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import java.time.ZoneOffset
import net.alummahnow.admin.R
import net.alummahnow.core.bridge.admin.AdminChannel
import net.alummahnow.core.bridge.admin.AdminDecision.Kind
import net.alummahnow.core.bridge.admin.AdminPerson
import net.alummahnow.core.bridge.admin.AdminWaitingKind
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.compactCount
import net.alummahnow.design.format.dateLabel
import net.alummahnow.design.format.isolate
import net.alummahnow.design.format.joinMeta
import net.alummahnow.design.format.numberLabel

/** Search, users and channels. */
@Composable
internal fun PeoplePage(state: BoardState) {
    var query by rememberSaveable { mutableStateOf("") }
    val now = state.board.figures.asOf
    val people = state.board.people.filter { p -> listOf(p.name, p.handle, p.email).any { it.contains(query, ignoreCase = true) } }
    val channels = state.board.channels.filter { c -> listOf(c.name, c.handle).any { it.contains(query, ignoreCase = true) } }
    CardGrid(Modifier.testTag("page-people")) {
        item(span = StaggeredGridItemSpan.FullLine) {
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth().testTag("people-search"),
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.board_people_search)) }
            )
        }
        if (people.isEmpty() && channels.isEmpty()) {
            item {
                NothingCard(
                    Icons.Outlined.Search,
                    stringResource(R.string.board_people_none),
                    stringResource(R.string.board_people_none_message)
                )
            }
        }
        if (people.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_people_title), Icons.Outlined.Group) {
                    DividedRows(people) { person ->
                        BoardRow(
                            title = person.name,
                            detail = joinMeta(person.tier, ago(person.joined, now)),
                            onClick = { state.show(BoardPage.Person(person.id)) },
                            modifier = Modifier.testTag("person-${person.id}")
                        ) { if (person.banned) Tag(stringResource(R.string.board_person_banned), bad) }
                    }
                }
            }
        }
        if (channels.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_channels_title), Icons.Outlined.Tv) {
                    DividedRows(channels) { channel ->
                        BoardRow(
                            title = channel.name,
                            detail = joinMeta(
                                aunString(R.string.board_channel_subscribers, compactCount(channel.subscribers)),
                                if (channel.verified) stringResource(R.string.board_channel_verified) else null
                            ),
                            onClick = { state.show(BoardPage.Channel(channel.id)) },
                            modifier = Modifier.testTag("channel-${channel.id}")
                        ) { if (channel.suspended) Tag(stringResource(R.string.board_channel_suspended), bad) }
                    }
                }
            }
        }
    }
}

/** An account and what an admin may do with it; what cannot be undone at once asks first. */
@Composable
internal fun PersonPage(state: BoardState, person: AdminPerson, onAct: (BoardAct) -> Unit) {
    CardGrid(Modifier.testTag("page-person")) {
        item {
            BoardCard(person.name, Icons.Outlined.Info) {
                if (person.banned) Tag(stringResource(R.string.board_person_banned), bad)
                FactLine(stringResource(R.string.board_person_email), person.email)
                FactLine(stringResource(R.string.board_person_tier), person.tier)
                FactLine(
                    stringResource(R.string.board_person_joined),
                    dateLabel(person.joined.atZone(ZoneOffset.UTC).toLocalDate())
                )
                FactLine(stringResource(R.string.board_person_videos), numberLabel(person.videos.toLong()))
                FactLine(stringResource(R.string.board_person_comments), numberLabel(person.comments.toLong()))
                FactLine(
                    stringResource(R.string.board_person_warnings),
                    numberLabel(person.warnings.toLong()),
                    alert = person.warnings > 0
                )
            }
        }
        val owned = state.board.channels.filter { it.id in person.channels }
        if (owned.isNotEmpty()) {
            item {
                BoardCard(stringResource(R.string.board_person_channels), Icons.Outlined.Tv) {
                    DividedRows(owned) { channel ->
                        BoardRow(
                            channel.name,
                            detail = aunString(R.string.board_channel_subscribers, compactCount(channel.subscribers)),
                            onClick = { state.show(BoardPage.Channel(channel.id)) }
                        )
                    }
                }
            }
        }
        item {
            Actions(listOf(BoardAct.WARN, BoardAct.TIER, if (person.banned) BoardAct.UNBAN else BoardAct.BAN), onAct)
        }
    }
}

/** What can be done here; each asks first ([BoardShell]). */
@Composable
private fun Actions(acts: List<BoardAct>, onAct: (BoardAct) -> Unit) {
    BoardCard(stringResource(R.string.board_actions), Icons.Outlined.TaskAlt) {
        DividedRows(acts) { act ->
            BoardRow(
                stringResource(act.label),
                detail = stringResource(act.about),
                onClick = { onAct(act) },
                modifier = Modifier.testTag("act-${act.name.lowercase()}")
            )
        }
    }
}

/** A channel: its numbers, whose it is, what people reported and what an admin may do with it. */
@Composable
internal fun ChannelPage(state: BoardState, channel: AdminChannel, onAct: (BoardAct) -> Unit) {
    CardGrid(Modifier.testTag("page-channel")) {
        item {
            PageHead(
                channel.name,
                isolate("@${channel.handle}"),
                when {
                    channel.suspended -> stringResource(R.string.board_channel_suspended)
                    channel.verified -> stringResource(R.string.board_channel_verified)
                    else -> null
                },
                alert = channel.suspended
            )
        }
        item {
            BoardCard(stringResource(R.string.board_facts), Icons.Outlined.Info) {
                FactLine(stringResource(R.string.board_channel_subscribers_name), numberLabel(channel.subscribers))
                FactLine(stringResource(R.string.board_channel_views), numberLabel(channel.views))
                FactLine(stringResource(R.string.board_person_videos), numberLabel(channel.videos.toLong()))
                FactLine(
                    stringResource(R.string.board_channel_created),
                    dateLabel(channel.created.atZone(ZoneOffset.UTC).toLocalDate())
                )
            }
        }
        if (channel.openReports > 0 && Kind.REPORTS in state.access.kinds) {
            item {
                BoardCard(stringResource(R.string.board_channel_reports), Icons.Outlined.Flag) {
                    BoardRow(
                        aunPlural(R.plurals.board_reports, channel.openReports, numberLabel(channel.openReports.toLong())),
                        alert = true,
                        onClick = { state.open(AdminWaitingKind.REPORTS) }
                    )
                }
            }
        }
        state.board.people.firstOrNull { it.id == channel.ownerId }?.let { owner ->
            item {
                BoardCard(stringResource(R.string.board_channel_owner), Icons.Outlined.Person) {
                    BoardRow(owner.name, detail = owner.email, onClick = { state.show(BoardPage.Person(owner.id)) })
                }
            }
        }
        item {
            Actions(
                listOf(
                    if (channel.verified) BoardAct.UNVERIFY else BoardAct.VERIFY,
                    if (channel.suspended) BoardAct.RESTORE else BoardAct.SUSPEND
                ),
                onAct
            )
        }
    }
}

/** Something done to an account or a channel: its name, what it means and what the app says afterwards. */
internal enum class BoardAct(val label: Int, val about: Int, val done: Int) {
    WARN(R.string.board_person_do_warn, R.string.board_person_do_warn_about, R.string.board_person_do_warn_done),
    TIER(R.string.board_person_do_tier, R.string.board_person_do_tier_about, R.string.board_person_do_tier_done),
    BAN(R.string.board_person_do_ban, R.string.board_person_do_ban_about, R.string.board_person_do_ban_done),
    UNBAN(R.string.board_person_do_unban, R.string.board_person_do_unban_about, R.string.board_person_do_unban_done),
    VERIFY(R.string.board_channel_do_verify, R.string.board_channel_do_verify_about, R.string.board_channel_do_verify_done),
    UNVERIFY(R.string.board_channel_do_unverify, R.string.board_channel_do_unverify_about, R.string.board_channel_do_unverify_done),
    SUSPEND(R.string.board_channel_do_suspend, R.string.board_channel_do_suspend_about, R.string.board_channel_do_suspend_done),
    RESTORE(R.string.board_channel_do_restore, R.string.board_channel_do_restore_about, R.string.board_channel_do_restore_done)
}
