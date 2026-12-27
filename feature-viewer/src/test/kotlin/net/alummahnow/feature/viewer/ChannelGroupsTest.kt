package net.alummahnow.feature.viewer

import net.alummahnow.core.bridge.studio.ChannelRole
import net.alummahnow.core.bridge.studio.StudioChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelGroupsTest {
    private fun channel(id: String, name: String, role: ChannelRole, isMain: Boolean = false) =
        StudioChannel(id, name, role = role, isMain = isMain)

    @Test fun `owned with the main one first, then managed by role and name`() {
        val groups = groupChannels(
            listOf(
                channel("m2", "Zad", ChannelRole.MODERATOR),
                channel("m1", "Beta", ChannelRole.EDITOR),
                channel("m0", "alpha", ChannelRole.EDITOR),
                channel("m3", "Yusr", ChannelRole.ADMIN),
                channel("o2", "Beta", ChannelRole.OWNER),
                channel("o3", "alpha", ChannelRole.OWNER),
                channel("o1", "Zad", ChannelRole.OWNER, isMain = true)
            )
        )
        assertEquals(listOf("o1", "o3", "o2"), groups.owned.map { it.id })
        assertEquals(listOf("m3", "m0", "m1", "m2"), groups.managed.map { it.id })
    }

    @Test fun `someone who only helps has no channels of their own`() {
        val groups = groupChannels(listOf(channel("m", "Beta", ChannelRole.EDITOR)))
        assertTrue(groups.owned.isEmpty())
        assertEquals(1, groups.managed.size)
    }
}
