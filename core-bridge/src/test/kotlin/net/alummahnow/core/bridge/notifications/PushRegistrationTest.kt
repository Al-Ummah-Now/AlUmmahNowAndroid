package net.alummahnow.core.bridge.notifications

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushRegistrationTest {
    private class FakeIds : InstallIdStore {
        var id: String? = null
        override fun current(): String? = id
        override fun save(id: String) {
            this.id = id
        }
    }

    private class FakeTokens(var token: String? = "fcm-1", val hangOnDelete: Boolean = false) : PushTokenSource {
        var deleted = 0
        override suspend fun token(): String? = token
        override suspend fun deleteToken() {
            if (hangOnDelete) awaitCancellation()
            deleted += 1
        }
    }

    private class FakeRegistrar(val failUnregister: Boolean = false, val hangUnregister: Boolean = false) : AppPushRegistrar {
        val registered = mutableListOf<Pair<String, String>>()
        val unregistered = mutableListOf<String>()
        override suspend fun register(app: String, installId: String, token: String, locale: String, appVersion: String) {
            registered += installId to token
        }

        override suspend fun unregister(installId: String) {
            if (hangUnregister) awaitCancellation()
            if (failUnregister) error("offline")
            unregistered += installId
        }
    }

    private fun registration(
        registrar: AppPushRegistrar,
        tokens: PushTokenSource,
        ids: InstallIdStore,
        available: Boolean = true
    ) = PushRegistration("viewer", registrar, tokens, ids, "1.0", { available }, timeoutMs = 1_000)

    @Test fun `registers under one stable install id`() = runTest {
        val registrar = FakeRegistrar()
        val ids = FakeIds()
        val push = registration(registrar, FakeTokens(), ids)
        assertTrue(push.register("en"))
        assertTrue(push.register("en"))
        assertEquals(2, registrar.registered.size)
        assertEquals(1, registrar.registered.map { it.first }.distinct().size)
        assertTrue(ids.id!!.matches(Regex("^[A-Za-z0-9_-]{8,64}$")))
    }

    @Test fun `no firebase or no token means no registration`() = runTest {
        val registrar = FakeRegistrar()
        assertFalse(registration(registrar, FakeTokens(), FakeIds(), available = false).register("en"))
        assertFalse(registration(registrar, FakeTokens(token = null), FakeIds()).register("en"))
        assertTrue(registrar.registered.isEmpty())
    }

    @Test fun `sign-out deletes the row and the token, then rotates the install id`() = runTest {
        val registrar = FakeRegistrar()
        val tokens = FakeTokens()
        val ids = FakeIds()
        val push = registration(registrar, tokens, ids)
        push.register("en")
        val before = ids.id
        push.unregisterBeforeSignOut()
        assertEquals(listOf(before), registrar.unregistered)
        assertEquals(1, tokens.deleted)
        assertNotEquals(before, ids.id)
    }

    @Test fun `an offline sign-out still rotates, so the next account never hits the old row`() = runTest {
        val ids = FakeIds()
        val push = registration(FakeRegistrar(failUnregister = true), FakeTokens(), ids)
        push.register("en")
        val before = ids.id
        push.unregisterBeforeSignOut()
        assertNotEquals(before, ids.id)
    }

    @Test fun `a hanging network never blocks sign-out`() = runTest {
        val ids = FakeIds()
        val push = registration(FakeRegistrar(hangUnregister = true), FakeTokens(hangOnDelete = true), ids)
        push.register("en")
        val before = ids.id
        push.unregisterBeforeSignOut()
        assertNotEquals(before, ids.id)
    }
}
