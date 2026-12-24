package net.alummahnow.admin

import java.io.IOException
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.alummahnow.admin.board.AdminFailure
import net.alummahnow.admin.board.Fetched
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.AdminHttp
import net.alummahnow.core.bridge.admin.AdminRefusal
import net.alummahnow.core.bridge.admin.ReviewError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What a page shows while it reads, when that fails, and when the answer comes late. */
class FetchedTest {
    private var now: Instant = NOON
    private val told = mutableListOf<AdminFailure>()
    private val source = Fetched<Int>({ now }) { told += it }

    @Before fun quiet() {
        AunLog.enabled = false
    }

    @Test fun `the last good answer stays when reading fails, and is read again soon`() = runBlocking {
        assertTrue(source.isOlderThan(60))
        source.load { 1 }
        assertFalse(source.isOlderThan(60))
        now = now.plusSeconds(60)
        assertTrue(source.isOlderThan(60))
        source.load { throw CoreError.Network(IOException()) }
        assertEquals(1 to AdminFailure.OFFLINE, source.value to source.failure)
        assertTrue("a failed reading is not a fresh one", source.isOlderThan(3600))
        source.load { 2 }
        assertEquals(2 to null, source.value to source.failure)
    }

    @Test fun `what a person may no longer see goes away`() = runBlocking {
        val errors = mapOf(
            ReviewError.NotStaff() to AdminFailure.FORBIDDEN,
            CoreError.Http(403) to AdminFailure.FORBIDDEN,
            CoreError.NotSignedIn() to AdminFailure.SIGNED_OUT,
            ReviewError.PasskeyRequired() to AdminFailure.PASSKEY,
            AdminRefusal("passkey_required") to AdminFailure.PASSKEY,
            CoreError.Unavailable(AdminHttp.FEATURE_OFF) to AdminFailure.OFF
        )
        for ((error, why) in errors) {
            source.load { 1 }
            told.clear()
            source.load { throw error }
            assertNull(why.name, source.value)
            assertEquals(listOf(why), told)
        }
    }

    @Test fun `an answer to an earlier question is dropped`() = runBlocking {
        val slow = CompletableDeferred<Int>()
        val first = launch(Dispatchers.Unconfined) { source.load { slow.await() } }
        source.load { 2 }
        slow.complete(1)
        first.join()
        assertEquals(2, source.value)
    }

    @Test fun `an answer on its way is dropped when the page starts over`() = runBlocking {
        val slow = CompletableDeferred<Int>()
        val first = launch(Dispatchers.Unconfined) { source.load { slow.await() } }
        source.clear()
        slow.complete(1)
        first.join()
        assertNull(source.value)
    }

    @Test fun `leaving the page is not a failure`() = runBlocking {
        val left = runCatching { source.load { throw CancellationException() } }
        assertTrue(left.exceptionOrNull() is CancellationException)
        assertNull(source.failure)
    }

    @Test fun `the old answer goes when it is about something else`() = runBlocking {
        source.load { 1 }
        source.load(keepsOld = false) { throw CoreError.Network(IOException()) }
        assertEquals(null to AdminFailure.OFFLINE, source.value to source.failure)
    }
}
