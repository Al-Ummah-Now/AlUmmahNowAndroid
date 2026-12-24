package net.alummahnow.feature.studio.team

import androidx.compose.ui.test.junit4.createComposeRule
import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.TeamActivity
import net.alummahnow.core.bridge.studio.TeamInvite
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Our own word starts a line with a capital; a person's name keeps the spelling they chose. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class TeamTextTest {
    @get:Rule val compose = createComposeRule()

    private fun lines(language: String): List<String> {
        RuntimeEnvironment.setQualifiers(language)
        val at = "2026-12-01T00:00:00Z"
        val byEmail = TeamActivity("a", "invite_sent", at, newRole = ChannelRole.EDITOR)
        val added = TeamActivity("b", "member_added", at, actorId = "u", actorName = "amina", newRole = ChannelRole.EDITOR)
        val gone = TeamActivity("c", "member_left", at, actorId = TeamActivity.DELETED_USER)
        var lines = emptyList<String>()
        compose.setContent {
            lines = listOf(
                inviteName(TeamInvite("i", ChannelRole.EDITOR, at)),
                invitedText(null, ChannelRole.EDITOR),
                invitedText("amina", ChannelRole.EDITOR),
                activityText(byEmail),
                activityText(added),
                activityText(gone)
            )
        }
        compose.waitForIdle()
        return lines.map { line -> line.filterNot { it in '\u2066'..'\u2069' } }
    }

    @Test
    fun `our own word starts the line with a capital`() = assertEquals(
        listOf(
            "Someone",
            "Someone invited you as Editor",
            "amina invited you as Editor",
            "Someone invited someone by email as Editor",
            "amina added someone as Editor",
            "A deleted account left the channel"
        ),
        lines("en-ldltr")
    )

    @Test
    fun `Arabic has no capitals to add`() = assertEquals(
        listOf(
            "شخص",
            "دعاك شخص بدور محرر",
            "دعاك amina بدور محرر",
            "دعا شخص شخصًا عبر البريد الإلكتروني بدور محرر",
            "أضاف amina شخص بدور محرر",
            "غادر حساب محذوف القناة"
        ),
        lines("ar-ldrtl")
    )
}
