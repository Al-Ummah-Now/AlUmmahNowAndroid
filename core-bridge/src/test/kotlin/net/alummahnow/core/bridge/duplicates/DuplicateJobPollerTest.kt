package net.alummahnow.core.bridge.duplicates

import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.studio.core.StudioMappers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateJobPollerTest {
    private fun job(status: DuplicateJobStatus, processed: Int = 0, total: Int? = 2) = DuplicateJob(
        id = "job-1",
        kind = DuplicateJobKind.SCAN,
        status = status,
        createdAt = "2026-12-12T10:00:00Z",
        processed = processed,
        total = total
    )

    @Test
    fun `polls active job with exponential backoff capped at 30 seconds until terminal`() = runTest {
        val sequence = ArrayDeque(
            listOf(
                job(DuplicateJobStatus.RUNNING, processed = 1),
                job(DuplicateJobStatus.RUNNING, processed = 1),
                job(DuplicateJobStatus.RETRYING, processed = 1),
                job(DuplicateJobStatus.RUNNING, processed = 2),
                job(DuplicateJobStatus.RUNNING, processed = 2),
                job(DuplicateJobStatus.SUCCEEDED, processed = 2)
            )
        )
        val delays = mutableListOf<Long>()
        val updates = mutableListOf<DuplicateJobStatus>()
        val poller = DuplicateJobPoller(
            fetchJob = { sequence.removeFirst() },
            sleep = { delays += it },
            jitterFraction = { 1.0 }
        )

        val finalJob = poller.pollUntilTerminal(job(DuplicateJobStatus.QUEUED), onUpdate = { updates += it.status })

        assertEquals(DuplicateJobStatus.SUCCEEDED, finalJob.status)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), delays)
        assertEquals(
            listOf(
                DuplicateJobStatus.QUEUED,
                DuplicateJobStatus.RUNNING,
                DuplicateJobStatus.RUNNING,
                DuplicateJobStatus.RETRYING,
                DuplicateJobStatus.RUNNING,
                DuplicateJobStatus.RUNNING,
                DuplicateJobStatus.SUCCEEDED
            ),
            updates
        )
    }

    @Test
    fun `terminal initial job returns immediately without sleeping`() = runTest {
        var fetches = 0
        var sleeps = 0
        val poller = DuplicateJobPoller(
            fetchJob = {
                fetches++
                job(DuplicateJobStatus.SUCCEEDED)
            },
            sleep = { sleeps++ }
        )
        val result = poller.pollUntilTerminal(job(DuplicateJobStatus.FAILED))
        assertEquals(DuplicateJobStatus.FAILED, result.status)
        assertEquals(0, fetches)
        assertEquals(0, sleeps)
    }

    @Test
    fun `feature_off error aborts polling immediately`() = runTest {
        var fetches = 0
        val poller = DuplicateJobPoller(
            fetchJob = {
                fetches++
                throw DuplicateApiException(DuplicateErrorCode.FEATURE_OFF, httpStatus = 404)
            },
            sleep = {},
            jitterFraction = { 1.0 }
        )
        val error = runCatching { poller.pollUntilTerminal(job(DuplicateJobStatus.QUEUED)) }.exceptionOrNull()
        assertTrue(error is DuplicateApiException && error.errorCode == DuplicateErrorCode.FEATURE_OFF)
        assertEquals(1, fetches)
    }

    @Test
    fun `UserFeatures parses duplicates and studioDuplicates fail-closed`() {
        val both = StudioMappers.features("""{"features":{"duplicates":true,"studioDuplicates":true}}""")
        assertTrue(both.duplicates)
        assertTrue(both.studioDuplicates)

        val viewerOnly = StudioMappers.features("""{"features":{"duplicates":true,"studioDuplicates":false}}""")
        assertTrue(viewerOnly.duplicates)
        assertFalse(viewerOnly.studioDuplicates)

        val missing = StudioMappers.features("""{"features":{"upload":true}}""")
        assertFalse(missing.duplicates)
        assertFalse(missing.studioDuplicates)
    }
}
