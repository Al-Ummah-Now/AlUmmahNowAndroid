package net.alummahnow.feature.studio.team

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import net.alummahnow.core.bridge.studio.ChannelInvitation
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.ChannelTeam
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamInvite
import net.alummahnow.core.bridge.studio.TeamMember
import net.alummahnow.core.bridge.studio.TeamPerson
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.Device
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.WithFixtureImages
import net.alummahnow.feature.studio.channels.AccountSheet
import net.alummahnow.feature.studio.channels.FirstChannelActions
import net.alummahnow.feature.studio.channels.FirstChannelScreen
import net.alummahnow.feature.studio.channels.FirstChannelStep
import net.alummahnow.feature.studio.channels.FirstChannelUiState
import net.alummahnow.feature.studio.channels.TeamRows
import net.alummahnow.feature.studio.shoot
import net.alummahnow.feature.studio.shootLong
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val NOW = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()

/** Made-up people and channels, named in the language of the picture. */
private class TeamFixture(lang: Lang) {
    private val ar = lang == Lang.AR
    private fun say(en: String, arabic: String) = if (ar) arabic else en
    val amina = say("Amina Yusuf", "أمينة يوسف")
    val yusuf = say("Yusuf Rahman", "يوسف رحمن")
    val maryam = say("Maryam Idris", "مريم إدريس")
    val bilal = say("Bilal Kareem", "بلال كريم")

    fun channel(role: ChannelRole) = StudioChannel(
        "c1",
        "Evening Lessons",
        mapOf("ar" to "دروس المساء"),
        handle = "eveninglessons",
        role = role,
        capabilities = teamCapabilities(role)
    )

    fun people(you: ChannelRole) = listOf(
        TeamMember("u1", ChannelRole.OWNER, amina, isYou = you == ChannelRole.OWNER),
        TeamMember("u2", ChannelRole.ADMIN, yusuf, isYou = you == ChannelRole.ADMIN),
        TeamMember("u3", ChannelRole.EDITOR, maryam),
        TeamMember("u4", ChannelRole.MODERATOR, bilal)
    )

    val invites = listOf(
        TeamInvite("i1", ChannelRole.ADMIN, "2027-01-04T15:00:00Z", say("Khadija Noor", "خديجة نور")),
        TeamInvite("i2", ChannelRole.EDITOR, "2026-12-24T18:00:00Z", inviteeEmail = "bilal@example.org")
    )

    fun team(you: ChannelRole) = ChannelTeam(people(you), invites)

    val found = listOf(TeamPerson("c5", maryam, "maryam"), TeamPerson("c6", say("Maryam’s Kitchen", "مطبخ مريم"), "maryamkitchen"))

    private fun entry(id: String, action: String, at: String, actor: String, target: String?, old: ChannelRole?, new: ChannelRole?) =
        TeamActivity(id, action, at, "u1", actor, target?.let { "u9" }, target, old, new)

    val activity = listOf(
        entry("e1", "role_changed", "2026-12-24T11:20:00Z", amina, bilal, ChannelRole.EDITOR, ChannelRole.MODERATOR),
        entry("e2", "invite_sent", "2026-12-24T09:00:00Z", yusuf, null, null, ChannelRole.EDITOR),
        entry("e3", "video_deleted", "2026-12-23T09:00:00Z", yusuf, null, null, null)
            .copy(via = TeamActivity.Via("Studio CLI", "Helper", agentReported = true)),
        entry("e4", "invite_accepted", "2026-12-20T09:00:00Z", maryam, null, null, ChannelRole.EDITOR),
        entry("e5", "member_removed", "2026-12-10T09:00:00Z", amina, null, null, null)
            .copy(targetUserId = TeamActivity.DELETED_USER)
    )

    val invitations = listOf(
        ChannelInvitation("r1", ChannelRole.EDITOR, channel(ChannelRole.EDITOR), "2027-01-04T15:00:00Z", amina),
        ChannelInvitation(
            "r2",
            ChannelRole.MODERATOR,
            StudioChannel("c2", "Community Kitchen", mapOf("ar" to "مطبخ الجماعة"), handle = "communitykitchen"),
            "2026-12-24T18:00:00Z",
            yusuf
        )
    )
}

/** Every state of the Permissions and Channel invitations pages: en/ar, dark/light, phone/tablet. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TeamShotsTest(private val name: String) {
    private fun error(text: Int, place: TeamPlace) = TeamMessage(text, true, place)

    private fun team(f: TeamFixture): Pair<TeamUiState, ChannelRole>? {
        val owner = TeamUiState(f.team(ChannelRole.OWNER))
        val admin = TeamUiState(f.team(ChannelRole.ADMIN))
        return when (name) {
            "owner" -> owner to ChannelRole.OWNER
            "admin" -> admin to ChannelRole.ADMIN
            "invited" -> owner.copy(
                role = ChannelRole.ADMIN,
                message = TeamMessage(R.string.studio_team_invited, false, TeamPlace.Form)
            ) to ChannelRole.OWNER
            "suggestions" -> owner.copy(invitee = "@mar", people = f.found) to ChannelRole.OWNER
            "invite_refused" -> owner.copy(
                invitee = "maryam@example.org",
                message = error(R.string.studio_team_errors_already_invited, TeamPlace.Form)
            ) to ChannelRole.OWNER
            "refused" -> admin.copy(message = error(R.string.studio_team_errors_forbidden, TeamPlace.Member("u3"))) to ChannelRole.ADMIN
            "saving" -> owner.copy(busy = TeamPlace.Member("u3")) to ChannelRole.OWNER
            "empty" -> TeamUiState(ChannelTeam(f.people(ChannelRole.OWNER).take(1))) to ChannelRole.OWNER
            "loading" -> TeamUiState() to ChannelRole.OWNER
            "load_failed" -> TeamUiState(loadError = R.string.studio_team_errors_load_failed) to ChannelRole.OWNER
            "no_access" -> TeamUiState(loadError = R.string.studio_team_no_access) to ChannelRole.EDITOR
            "activity" -> owner.copy(activity = TeamActivityState(f.activity, cursor = "n")) to ChannelRole.OWNER
            "activity_empty" -> owner.copy(activity = TeamActivityState(emptyList())) to ChannelRole.OWNER
            "activity_failed" -> owner.copy(activity = TeamActivityState(failed = true)) to ChannelRole.OWNER
            else -> null
        }
    }

    private fun invitations(f: TeamFixture): InvitationsUiState {
        val list = f.invitations
        return when (name) {
            "invitations" -> InvitationsUiState(list)
            "invitations_accepted" -> InvitationsUiState(
                list.drop(1),
                message = InvitationMessage(R.string.studio_team_accepted, false, "r1", list.first().channel)
            )
            "invitations_refused" -> InvitationsUiState(
                list,
                message = InvitationMessage(R.string.studio_team_errors_shared_limit, true, "r1")
            )
            "invitations_empty" -> InvitationsUiState(emptyList())
            "invitations_failed" -> InvitationsUiState(failed = true)
            else -> error(name)
        }
    }

    @Composable
    private fun Shown(lang: Lang) {
        val f = TeamFixture(lang)
        val shown = team(f)
        CompositionLocalProvider(LocalNowMs provides { NOW }) {
            when {
                shown != null -> TeamScreen(
                    shown.first,
                    f.channel(shown.second),
                    TeamActions(),
                    onBack = {},
                    firstTab = if (name.startsWith("activity")) 1 else 0
                )
                name == "first_channel" -> FirstChannelScreen(
                    FirstChannelUiState.Page(FirstChannelStep.Form()),
                    FirstChannelActions(invitations = 2),
                    "videos.example.org"
                )
                else -> InvitationsScreen(invitations(f), setOf("c1"), InvitationsActions(), {})
            }
        }
    }

    private fun shootPhone(mode: ThemeMode) = Lang.entries.forEach { lang -> shootLong("team_$name", lang, mode) { Shown(lang) } }

    @Test fun darkPhone() = shootPhone(ThemeMode.DARK)

    @Test fun lightPhone() = shootPhone(ThemeMode.LIGHT)

    @Test fun darkTablet() =
        Lang.entries.forEach { lang -> shoot("team_$name", lang, ThemeMode.DARK, Device.TABLET) { Shown(lang) } }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun names() = listOf(
            "owner", "admin", "invited", "suggestions", "invite_refused", "refused", "saving", "empty", "loading", "load_failed",
            "no_access", "activity", "activity_empty", "activity_failed", "invitations", "invitations_accepted",
            "invitations_refused", "invitations_empty", "invitations_failed", "first_channel"
        )
    }
}

/** What opens over a page: the role menu, both confirmations and the account sheet's rows. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class TeamOverlayShotsTest(private val name: String) {
    @get:Rule val compose = createComposeRule()

    private fun waitFor(tag: String) =
        compose.waitUntil(WAIT_MS) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Composable
    private fun Shown(f: TeamFixture) {
        val editor = f.channel(ChannelRole.EDITOR)
        TeamScreen(TeamUiState(f.team(ChannelRole.OWNER)), f.channel(ChannelRole.OWNER), TeamActions(), {})
        when (name) {
            "leave" -> LeaveChannelDialog(editor, onLeave = { false }, onDismiss = {})
            "sheet" -> AccountSheet(
                accounts = listOf(StudioAccount("u1", f.amina, "amina.yusuf@example.org", null, null, false)),
                activeUserId = "u1",
                channel = f.channel(ChannelRole.ADMIN),
                onSwitchAccount = {},
                onAddAccount = {},
                onSignOut = {},
                onSwitchChannel = {},
                onDismiss = {},
                webHost = "videos.example.org",
                onThemeAndLanguage = {},
                team = TeamRows(onPermissions = {}, onLeave = {}, invitations = 2)
            )
        }
    }

    private fun shootOver(lang: Lang, mode: ThemeMode, device: Device) {
        RuntimeEnvironment.setQualifiers("${lang.qualifier}-${device.qualifier}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val f = TeamFixture(lang)
        compose.setContent {
            AunTheme(mode = mode) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    WithFixtureImages { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Shown(f) } }
                }
            }
        }
        when (name) {
            "remove" -> {
                compose.onNodeWithTag("team-remove-u3").performClick()
                waitFor("confirm-ok")
            }
            "roles" -> {
                compose.onNodeWithTag("team-role-u3").performClick()
                waitFor("team-role-u3-admin")
            }
            "leave" -> {
                compose.onNodeWithTag("confirm-ok").performClick()
                waitFor("leave-error")
            }
            else -> waitFor("channel-permissions")
        }
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        val file = "team_over_${name}_${lang.name.lowercase()}_${mode.name.lowercase()}_${device.name.lowercase()}"
        captureScreenRoboImage("src/test/screenshots/$file.png")
    }

    @Test fun enDarkPhone() = shootOver(Lang.EN, ThemeMode.DARK, Device.PHONE)

    @Test fun enLightPhone() = shootOver(Lang.EN, ThemeMode.LIGHT, Device.PHONE)

    @Test fun arDarkPhone() = shootOver(Lang.AR, ThemeMode.DARK, Device.PHONE)

    @Test fun arLightPhone() = shootOver(Lang.AR, ThemeMode.LIGHT, Device.PHONE)

    @Test fun enDarkTablet() = shootOver(Lang.EN, ThemeMode.DARK, Device.TABLET)

    @Test fun arDarkTablet() = shootOver(Lang.AR, ThemeMode.DARK, Device.TABLET)

    companion object {
        private const val WAIT_MS = 5_000L
        private const val SETTLE_MS = 1_000L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun names() = listOf("remove", "roles", "leave", "sheet")
    }
}
