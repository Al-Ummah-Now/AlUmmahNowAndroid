package net.alummahnow.viewer

import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.viewer.LocalText
import net.alummahnow.fixtures.FakeViewerRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerIdentitySessionTest {
    private val account = FakeAccountSession.SALMA
    private val channel = StudioChannel("noor", "Noor")

    @Test
    fun usesTheProfilePhotoAndLocalizedNameWithoutLeakingAnEmailOrHandle() {
        val login = AuthState.SignedIn(account.userId, "salma@example.com", avatarUrl = "https://fixture.invalid/old")
        val profile = FakeViewerRepository().profileState.copy(
            displayName = "@salma",
            displayNameText = LocalText("@salma"),
            avatarUrl = "https://fixture.invalid/current"
        )
        val face = withProfileFace(login, profile, "ar") as AuthState.SignedIn
        assertEquals("سلمى حداد", face.displayName)
        assertEquals(profile.avatarUrl, face.avatarUrl)
        assertEquals("", (withProfileFace(login, null, "en") as AuthState.SignedIn).displayName)
        assertNull((withProfileFace(login, profile.copy(avatarUrl = null), "en") as AuthState.SignedIn).avatarUrl)
    }

    @Test
    fun restoresTheAccountChoiceAndClearsARevokedChannel() {
        assertEquals("user:${account.userId}", viewerIdentityKey(account.userId, null))
        val session = FakeAccountSession().apply { sign(account) }
        ViewerIdentitySession(session).select(account.userId, channel.id, listOf(channel))
        val restored = FakeAccountSession().apply { sign(session.accounts.value.single()) }
        val identities = ViewerIdentitySession(restored)
        identities.reconcile(account.userId, listOf(channel))
        assertEquals(channel.id, restored.active.value?.activeChannelId)
        identities.reconcile(account.userId, emptyList())
        assertNull(restored.active.value?.activeChannelId)
    }

    @Test
    fun staleAccountRefreshAndUnavailableSelectionsCannotReplaceAnotherAccountsChoice() {
        val session = FakeAccountSession().apply { sign(account.copy(activeChannelId = channel.id)) }
        val identities = ViewerIdentitySession(session)
        identities.reconcile("other-user", emptyList())
        identities.select("other-user", null, emptyList())
        identities.select(account.userId, "absent", listOf(channel))
        assertEquals(channel.id, session.active.value?.activeChannelId)
        identities.select(account.userId, null, listOf(channel))
        assertNull(session.active.value?.activeChannelId)
    }
}
