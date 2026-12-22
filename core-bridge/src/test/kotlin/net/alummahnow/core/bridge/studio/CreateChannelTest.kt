package net.alummahnow.core.bridge.studio

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.SupportLinks
import net.alummahnow.core.bridge.studio.core.CoreStudioRepository
import net.alummahnow.core.bridge.studio.core.StudioMappers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreateChannelTest {
    private fun repo(answer: (PathCall) -> String) = CoreStudioRepository(client = { error("unused") }, executePath = { answer(it) })

    @Test
    fun `createChannel posts the name once and owns the answer's channel`() = runTest {
        val calls = mutableListOf<PathCall>()
        val channel = repo {
            calls += it
            """{"success":true,"result":{"channel":{"id":"c9","name":"Mine","handle":"mine"}}}"""
        }.createChannel(" Mine ")
        assertEquals(StudioChannel("c9", "Mine", handle = "mine", role = ChannelRole.OWNER), channel)
        assertEquals("POST /api/channels", "${calls.single().method} ${calls.single().pathTemplate}")
        assertEquals("""{"name":"Mine"}""", calls.single().bodyJson)
        assertNotNull(calls.single().idempotencyKey)
    }

    @Test
    fun `each refusal of a channel has its reason`() = runTest {
        suspend fun failure(e: Exception) = runCatching { repo { throw e }.createChannel("x") }.exceptionOrNull()
        suspend fun reason(e: Exception) = (failure(e) as StudioError.ChannelRefused).reason
        fun forbidden(code: String) = AunException.Forbidden(code, "no")
        assertEquals(ChannelRefusal.NOT_ALLOWED, reason(forbidden("uploads_by_invitation")))
        assertEquals(ChannelRefusal.NO_MORE, reason(forbidden("channel_limit")))
        assertEquals(ChannelRefusal.TERMS_REQUIRED, reason(forbidden("terms_required")))
        assertEquals(ChannelRefusal.SUSPENDED, reason(forbidden("videos_banned")))
        assertEquals(ChannelRefusal.PENDING_DELETION, reason(forbidden("videos_account_pending_deletion")))
        assertEquals(ChannelRefusal.NAME_TAKEN, reason(AunException.Conflict(null, "taken")))
        assertEquals(ChannelRefusal.NAME_INVALID, reason(AunException.InvalidInput(null, "bad")))
        assertEquals(ChannelRefusal.NO_PROFILE, reason(AunException.NotFound(null, "User profile not found")))
        assertTrue(failure(forbidden("something_new")) is StudioError.Forbidden)
        assertTrue(failure(AunException.Http(503u, "creator_access_unavailable", "x")) is CoreError.Http)
        assertTrue(failure(AunException.Offline()) is CoreError.Network)
    }

    @Test
    fun `accountStanding reads the restriction from the profile's refusal`() = runTest {
        suspend fun standing(e: Exception) = repo { throw e }.accountStanding()
        assertEquals(AccountStanding.GOOD, repo { """{"success":true,"result":{}}""" }.accountStanding())
        assertEquals(AccountStanding.SUSPENDED, standing(AunException.Forbidden("videos_banned", "no")))
        assertEquals(AccountStanding.PENDING_DELETION, standing(AunException.Forbidden("videos_account_pending_deletion", "no")))
        assertEquals(AccountStanding.NO_PROFILE, standing(AunException.NotFound(null, "none")))
        assertTrue(runCatching { standing(AunException.Http(500u, null, "x")) }.exceptionOrNull() is CoreError.Http)
    }

    @Test
    fun `creatorAccess reads the tier's channels, the upgrade page and a pending deletion`() {
        val access = StudioMappers.creatorAccess(
            """{"success":true,"result":{"canCreateChannel":false,"tier":{"name":"A","channels":true},
                "upgradeMode":"request","pendingDeletion":true}}"""
        )
        assertTrue(access.tierHasChannels && access.pendingDeletion && !access.canCreateChannel)
        assertEquals(UpgradeMode.REQUEST, access.upgradeMode)
        assertNull(StudioMappers.creatorAccess("""{"success":true,"result":{"upgradeMode":"new"}}""").upgradeMode)
    }

    @Test
    fun `the upgrade page is the site's own, in the app's language`() {
        assertEquals("https://videos.example.org/ar/upgrade", SupportLinks.upgradeUrl("ar", "videos.example.org"))
        assertEquals("https://videos.example.org/en/upgrade", SupportLinks.upgradeUrl("en", "videos.example.org"))
    }
}
