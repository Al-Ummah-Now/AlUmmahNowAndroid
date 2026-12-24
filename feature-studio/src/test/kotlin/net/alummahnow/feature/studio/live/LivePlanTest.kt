package net.alummahnow.feature.studio.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure engine rules: playlists, segment numbers, 30 s queue, bitrate steps, and audio conversion. */
class LivePlanTest {
    private val epochMs = 1_797_811_200_500L // 2026-12-21T00:00:00.500Z

    private fun segment(number: Long, duration: Double = 2.0, bitrate: Int = LiveFormat.MAX_BITRATE) =
        LiveSegment(number = number, run = 0, data = ByteArray(0), durationSeconds = duration, epochMs = epochMs, bitrate = bitrate)

    @Test
    fun `mainPlaylist names the one rendition in landscape and upright`() {
        val wide = LiveFormat(isUpright = false).mainPlaylist
        assertTrue(wide.startsWith("#EXTM3U\n"))
        assertTrue(wide.contains("""CODECS="avc1.4D401F,mp4a.40.2",RESOLUTION=1280x720,FRAME-RATE=30.000""" + "\n720/index.m3u8\n"))
        assertTrue(LiveFormat(isUpright = true).mainPlaylist.contains("RESOLUTION=720x1280"))
    }

    @Test
    fun `playlist keeps the last six segments`() {
        val playlist = LivePlaylist()
        for (number in 100L until 108L) {
            playlist.add(number, 2.0, epochMs, "init.mp4")
        }
        val lines = playlist.text.trimEnd().split("\n")
        assertEquals((102L until 108L).map { "seg_$it.m4s" }, lines.filterNot { it.startsWith("#") })
        assertTrue(lines.contains("#EXT-X-MEDIA-SEQUENCE:102"))
        assertTrue(lines.contains("#EXT-X-TARGETDURATION:2"))
        assertTrue(lines.contains("#EXTINF:2.000,"))
        assertTrue(lines.contains("#EXT-X-PROGRAM-DATE-TIME:2026-12-21T00:00:00.500Z"))
        assertEquals(listOf("""#EXT-X-MAP:URI="init.mp4""""), lines.filter { it.startsWith("#EXT-X-MAP") })
        assertFalse(lines.contains("#EXT-X-DISCONTINUITY"))
    }

    @Test
    fun `hole in numbers writes discontinuity and mediaSequence still advances by one`() {
        val playlist = LivePlaylist()
        for (number in listOf(10L, 11L, 15L, 16L)) {
            playlist.add(number, 2.0, epochMs, "init.mp4")
        }
        assertTrue(
            playlist.text.contains(
                "#EXT-X-DISCONTINUITY\n#EXT-X-PROGRAM-DATE-TIME:2026-12-21T00:00:00.500Z\n#EXTINF:2.000,\nseg_15.m4s"
            )
        )
        for (number in 17L..21L) playlist.add(number, 2.0, epochMs, "init.mp4")
        // 10, 11 and 15 left the list: three segments, one of them discontinuous.
        assertEquals(listOf(16L, 17L, 18L, 19L, 20L, 21L), playlist.entries.map { it.number })
        assertEquals(13L, playlist.mediaSequence)
        assertEquals(1, playlist.discontinuitySequence)
    }

    @Test
    fun `encoder restart names its own init file and rounds extinf to three decimals`() {
        val playlist = LivePlaylist()
        playlist.add(1L, 2.0, epochMs, "init.mp4")
        playlist.add(3L, 1.23456, epochMs, "init_1.mp4")
        assertTrue(playlist.text.contains("#EXT-X-DISCONTINUITY\n#EXT-X-MAP:URI=\"init_1.mp4\"\n"))
        assertTrue(playlist.text.contains("#EXTINF:1.235,"))
    }

    @Test
    fun `segment numbers start at unix clock and skip one on encoder restart`() {
        val numbers = LiveSegmentNumbers()
        val given = listOf(0, 0, 1, 1).map { run -> numbers.next(run, epochMs, storedSegment = null) }
        assertEquals(listOf(1_797_811_200L, 1_797_811_201L, 1_797_811_203L, 1_797_811_204L), given)
    }

    @Test
    fun `segment numbers never go backwards when clock jumps back`() {
        val numbers = LiveSegmentNumbers()
        assertEquals(1_797_900_002L, numbers.next(run = 0, nowEpochMs = epochMs, storedSegment = 1_797_900_000L))
    }

    @Test
    fun `queue holds thirty seconds and drops oldest`() {
        val queue = LiveSegmentQueue()
        for (number in 1L..15L) queue.append(segment(number, duration = 2.0001))
        assertEquals(0, queue.dropped)
        queue.append(segment(16L))
        assertEquals(1, queue.dropped)
        assertEquals(2L, queue.first?.number)
        assertTrue(queue.seconds <= 30.01)
    }

    @Test
    fun `queue never drops the segment currently being sent`() {
        val queue = LiveSegmentQueue()
        for (number in 1L..15L) queue.append(segment(number))
        queue.isSending = true
        queue.append(segment(16L))
        assertEquals(listOf(1L, 3L), queue.segments.take(2).map { it.number })
    }

    @Test
    fun `bitrate steps down immediately and recovers slowly`() {
        val bitrate = LiveBitrate()
        bitrate.sent(segment(1L), tookSeconds = 2.1, waitingSeconds = 2.0)
        assertEquals(1_800_000, bitrate.current)
        // Encoded before the step down: does not push down a second time.
        bitrate.sent(segment(2L), tookSeconds = 3.0, waitingSeconds = 4.0)
        assertEquals(1_800_000, bitrate.current)
        bitrate.sent(segment(3L, bitrate = 1_800_000), tookSeconds = 2.5, waitingSeconds = 4.0)
        assertEquals(1_300_000, bitrate.current)
        repeat(LiveBitrate.CALM_SEGMENTS - 1) {
            bitrate.sent(segment(4L, bitrate = 1_300_000), tookSeconds = 0.4, waitingSeconds = 0.0)
        }
        assertEquals(1_300_000, bitrate.current)
        bitrate.sent(segment(5L, bitrate = 1_300_000), tookSeconds = 0.4, waitingSeconds = 0.0)
        assertEquals(1_800_000, bitrate.current)
    }

    @Test
    fun `bitrate stays within bounds`() {
        val bitrate = LiveBitrate()
        repeat(40) { bitrate.sent(segment(1L), tookSeconds = 0.1, waitingSeconds = 0.0) }
        assertEquals(2_500_000, bitrate.current)
        repeat(9) { bitrate.sent(segment(1L, bitrate = 0), tookSeconds = 9.0, waitingSeconds = 9.0) }
        assertEquals(LiveBitrate.STEPS.last(), bitrate.current)
    }

    @Test
    fun `toStereo48k duplicates mono and resamples 44_1k to 48k stereo`() {
        val mono48 = LiveAudioFrame(shortArrayOf(100, -200, 300), sampleRate = 48_000, channelCount = 1, timestampNs = 0L)
        assertEquals(listOf<Short>(100, 100, -200, -200, 300, 300), MediaCodecEncoderRun.toStereo48k(mono48).toList())

        val mono441 = LiveAudioFrame(ShortArray(441) { 1000 }, sampleRate = 44_100, channelCount = 1, timestampNs = 0L)
        val out = MediaCodecEncoderRun.toStereo48k(mono441)
        assertEquals(480 * 2, out.size)
        assertTrue(out.all { it == 1000.toShort() })
    }
}
