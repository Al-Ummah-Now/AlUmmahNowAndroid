package net.alummahnow.feature.studio.live

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Byte-level ISO/IEC 14496-12 + CMAF verification of [Fmp4Muxer]. */
class Fmp4MuxerTest {
    // Realistic H.264 Main Profile Level 3.1 SPS (0x67, 0x4D, 0x40, 0x1F, ...) and PPS (0x68, ...)
    private val rawSps = byteArrayOf(0x67, 0x4D, 0x40, 0x1F, 0x9A.toByte(), 0x74, 0x05, 0x01, 0xED.toByte())
    private val rawPps = byteArrayOf(0x68, 0xEE.toByte(), 0x3C, 0x80.toByte())

    // AAC-LC 48 kHz stereo AudioSpecificConfig (0x11 0x90)
    private val aacAsc = byteArrayOf(0x11, 0x90.toByte())

    private fun annexB(vararg nalus: Pair<Int, ByteArray>): ByteArray {
        val out = mutableListOf<Byte>()
        for ((startCodeLen, payload) in nalus) {
            if (startCodeLen == 4) out.add(0)
            out.add(0)
            out.add(0)
            out.add(1)
            for (b in payload) out.add(b)
        }
        return out.toByteArray()
    }

    @Test
    fun `extractSpsPps parses combined csd0 and separate csd0 csd1 with 3 and 4 byte start codes`() {
        val combined = annexB(4 to rawSps, 3 to rawPps)
        val (sps1, pps1) = Fmp4Muxer.extractSpsPps(combined)
        assertEquals(1, sps1.size)
        assertEquals(1, pps1.size)
        assertArrayEquals(rawSps, sps1.single())
        assertArrayEquals(rawPps, pps1.single())

        val (sps2, pps2) = Fmp4Muxer.extractSpsPps(annexB(4 to rawSps), annexB(4 to rawPps))
        assertArrayEquals(rawSps, sps2.single())
        assertArrayEquals(rawPps, pps2.single())
    }

    @Test
    fun `annexBToAvcc converts nalus to 4-byte length prefix and strips inline sps pps aud`() {
        val aud = byteArrayOf(0x09, 0x10)
        val idr = byteArrayOf(0x65, 0x88.toByte(), 0x84.toByte(), 0x21, 0x11)
        val sei = byteArrayOf(0x06, 0x05, 0x01, 0x00)
        val stream = annexB(4 to aud, 4 to rawSps, 3 to rawPps, 4 to sei, 4 to idr)

        val avcc = Fmp4Muxer.annexBToAvcc(stream)
        val buf = ByteBuffer.wrap(avcc)
        assertEquals(sei.size, buf.int)
        val readSei = ByteArray(sei.size).also { buf.get(it) }
        assertArrayEquals(sei, readSei)
        assertEquals(idr.size, buf.int)
        val readIdr = ByteArray(idr.size).also { buf.get(it) }
        assertArrayEquals(idr, readIdr)
        assertEquals(0, buf.remaining())
    }

    @Test
    fun `init segment contains valid ftyp moov tracks avcC esds and mvex for landscape and upright`() {
        for ((width, height) in listOf(1280 to 720, 720 to 1280)) {
            val init = Fmp4Muxer.buildInitSegment(
                video = Fmp4Muxer.VideoConfig(width, height, listOf(rawSps), listOf(rawPps)),
                audio = Fmp4Muxer.AudioConfig(audioSpecificConfig = aacAsc)
            )
            val topBoxes = parseBoxes(init)
            assertEquals(listOf("ftyp", "moov"), topBoxes.map { it.type })
            assertEquals(init.size, topBoxes.sumOf { it.size })
            assertEquals("isom", topBoxes[0].readFourCc(8))

            val moov = topBoxes[1]
            val moovChildren = parseBoxes(init, moov.offset + 8, moov.end)
            assertEquals(listOf("mvhd", "trak", "trak", "mvex"), moovChildren.map { it.type })

            verifyVideoTrack(init, moovChildren[1], width, height)
            verifyAudioTrack(init, moovChildren[2])

            val mvex = moovChildren[3]
            val trexes = parseBoxes(init, mvex.offset + 8, mvex.end)
            assertEquals(listOf("trex", "trex"), trexes.map { it.type })
            assertEquals(1, trexes[0].readU32(12))
            assertEquals(2, trexes[1].readU32(12))
        }
    }

    private fun verifyVideoTrack(init: ByteArray, videoTrak: Mp4Box, width: Int, height: Int) {
        val videoTrakChildren = parseBoxes(init, videoTrak.offset + 8, videoTrak.end)
        val vTkhd = videoTrakChildren.first { it.type == "tkhd" }
        assertEquals(1, vTkhd.readU32(20))
        assertEquals(width, vTkhd.readU32(84) ushr 16)
        assertEquals(height, vTkhd.readU32(88) ushr 16)

        val vMdia = videoTrakChildren.first { it.type == "mdia" }
        val vMdiaChildren = parseBoxes(init, vMdia.offset + 8, vMdia.end)
        assertEquals(Fmp4Muxer.VIDEO_TIMESCALE, vMdiaChildren.first { it.type == "mdhd" }.readU32(20))
        assertEquals("vide", vMdiaChildren.first { it.type == "hdlr" }.readFourCc(16))

        val vMinf = vMdiaChildren.first { it.type == "minf" }
        val vStbl = parseBoxes(init, vMinf.offset + 8, vMinf.end).first { it.type == "stbl" }
        val vStsd = parseBoxes(init, vStbl.offset + 8, vStbl.end).first { it.type == "stsd" }
        val avc1 = parseBoxes(init, vStsd.offset + 16, vStsd.end).single()
        assertEquals("avc1", avc1.type)
        assertEquals(width, avc1.readU16(32))
        assertEquals(height, avc1.readU16(34))

        val avcC = parseBoxes(init, avc1.offset + 86, avc1.end).firstOrNull { it.type == "avcC" }
        assertNotNull(avcC)
        assertEquals(1, avcC!!.readU8(8))
        assertEquals(0x4D, avcC.readU8(9))
        assertEquals(0x40, avcC.readU8(10))
        assertEquals(0x1F, avcC.readU8(11))
        assertEquals(0xFF, avcC.readU8(12))
        assertEquals(0xE1, avcC.readU8(13))
        assertEquals(rawSps.size, avcC.readU16(14))
        assertArrayEquals(rawSps, init.copyOfRange(avcC.offset + 16, avcC.offset + 16 + rawSps.size))
        val ppsPos = avcC.offset + 16 + rawSps.size
        assertEquals(1, init[ppsPos].toInt() and 0xFF)
        val ppsLen = ((init[ppsPos + 1].toInt() and 0xFF) shl 8) or (init[ppsPos + 2].toInt() and 0xFF)
        assertEquals(rawPps.size, ppsLen)
        assertArrayEquals(rawPps, init.copyOfRange(ppsPos + 3, ppsPos + 3 + rawPps.size))
    }

    private fun verifyAudioTrack(init: ByteArray, audioTrak: Mp4Box) {
        val audioTrakChildren = parseBoxes(init, audioTrak.offset + 8, audioTrak.end)
        assertEquals(2, audioTrakChildren.first { it.type == "tkhd" }.readU32(20))
        val aMdia = audioTrakChildren.first { it.type == "mdia" }
        val aMdiaChildren = parseBoxes(init, aMdia.offset + 8, aMdia.end)
        assertEquals(Fmp4Muxer.AUDIO_TIMESCALE, aMdiaChildren.first { it.type == "mdhd" }.readU32(20))
        assertEquals("soun", aMdiaChildren.first { it.type == "hdlr" }.readFourCc(16))
        val aMinf = aMdiaChildren.first { it.type == "minf" }
        val aStbl = parseBoxes(init, aMinf.offset + 8, aMinf.end).first { it.type == "stbl" }
        val aStsd = parseBoxes(init, aStbl.offset + 8, aStbl.end).first { it.type == "stsd" }
        val mp4a = parseBoxes(init, aStsd.offset + 16, aStsd.end).single()
        assertEquals("mp4a", mp4a.type)
        assertEquals(2, mp4a.readU16(24))
        assertEquals(48_000, mp4a.readU32(32) ushr 16)
        val esds = parseBoxes(init, mp4a.offset + 36, mp4a.end).single()
        assertEquals("esds", esds.type)
        assertTrue(containsSubarray(init.copyOfRange(esds.offset + 12, esds.end), aacAsc))
    }

    @Test
    fun `media segments have exact moof offsets continuous tfdt flags and mdat bytes`() {
        val keyNalu = Fmp4Muxer.annexBToAvcc(annexB(4 to byteArrayOf(0x65, 0x01, 0x02, 0x03, 0x04)))
        val pNalu1 = Fmp4Muxer.annexBToAvcc(annexB(4 to byteArrayOf(0x41, 0x10, 0x20)))
        val pNalu2 = Fmp4Muxer.annexBToAvcc(annexB(4 to byteArrayOf(0x41, 0x30, 0x40, 0x50)))
        val aac1 = byteArrayOf(0x21, 0x00, 0x49, 0x90.toByte())
        val aac2 = byteArrayOf(0x21, 0x01, 0x55, 0xAA.toByte(), 0x0F)

        val videoSamples1 = listOf(
            Fmp4Muxer.EncodedVideoSample(keyNalu, 3000, isSync = true),
            Fmp4Muxer.EncodedVideoSample(pNalu1, 3000, isSync = false),
            Fmp4Muxer.EncodedVideoSample(pNalu2, 3000, isSync = false)
        )
        val audioSamples1 = listOf(
            Fmp4Muxer.EncodedAudioSample(aac1, 1024),
            Fmp4Muxer.EncodedAudioSample(aac2, 1024)
        )

        val seg1 = Fmp4Muxer.buildMediaSegment(
            sequenceNumber = 1,
            videoBaseDecodeTime = 0L,
            videoSamples = videoSamples1,
            audioBaseDecodeTime = 0L,
            audioSamples = audioSamples1
        )
        val seg2 = Fmp4Muxer.buildMediaSegment(
            sequenceNumber = 2,
            videoBaseDecodeTime = 9000L,
            videoSamples = listOf(Fmp4Muxer.EncodedVideoSample(keyNalu, 3000, isSync = true)),
            audioBaseDecodeTime = 2048L,
            audioSamples = listOf(Fmp4Muxer.EncodedAudioSample(aac1, 1024))
        )

        verifySegment(seg1, expectedSeq = 1, expectedVideoTfdt = 0L, expectedAudioTfdt = 0L, videoSamples1, audioSamples1)
        verifySegment(
            seg2,
            expectedSeq = 2,
            expectedVideoTfdt = 9000L,
            expectedAudioTfdt = 2048L,
            listOf(Fmp4Muxer.EncodedVideoSample(keyNalu, 3000, isSync = true)),
            listOf(Fmp4Muxer.EncodedAudioSample(aac1, 1024))
        )
    }

    private fun verifySegment(
        bytes: ByteArray,
        expectedSeq: Int,
        expectedVideoTfdt: Long,
        expectedAudioTfdt: Long,
        videoSamples: List<Fmp4Muxer.EncodedVideoSample>,
        audioSamples: List<Fmp4Muxer.EncodedAudioSample>
    ) {
        val top = parseBoxes(bytes)
        assertEquals(listOf("styp", "moof", "mdat"), top.map { it.type })
        assertEquals(bytes.size, top.sumOf { it.size })

        val moof = top[1]
        val mdat = top[2]
        val moofChildren = parseBoxes(bytes, moof.offset + 8, moof.end)
        assertEquals(listOf("mfhd", "traf", "traf"), moofChildren.map { it.type })

        val mfhd = moofChildren[0]
        assertEquals(expectedSeq, mfhd.readU32(12))

        // Video traf
        val vTraf = parseBoxes(bytes, moofChildren[1].offset + 8, moofChildren[1].end)
        assertEquals(listOf("tfhd", "tfdt", "trun"), vTraf.map { it.type })
        assertEquals(0x020000, vTraf[0].readU32(8) and 0x00FFFFFF) // default-base-is-moof
        assertEquals(1, vTraf[0].readU32(12)) // track 1
        assertEquals(1, vTraf[1].readU8(8)) // tfdt version 1 (64-bit)
        assertEquals(expectedVideoTfdt, vTraf[1].readU64(12))

        val vTrun = vTraf[2]
        assertEquals(videoSamples.size, vTrun.readU32(12))
        val vDataOffset = vTrun.readU32(16)
        assertEquals(mdat.offset + 8, moof.offset + vDataOffset)

        var cursor = moof.offset + vDataOffset
        for (i in videoSamples.indices) {
            val entryOffset = 20 + i * 12
            assertEquals(videoSamples[i].durationTicks, vTrun.readU32(entryOffset))
            val sampleSize = vTrun.readU32(entryOffset + 4)
            assertEquals(videoSamples[i].avccData.size, sampleSize)
            val expectedFlags = if (videoSamples[i].isSync) Fmp4Muxer.VIDEO_SYNC_FLAGS else Fmp4Muxer.VIDEO_NON_SYNC_FLAGS
            assertEquals(expectedFlags, vTrun.readU32(entryOffset + 8))
            assertArrayEquals(videoSamples[i].avccData, bytes.copyOfRange(cursor, cursor + sampleSize))
            cursor += sampleSize
        }

        // Audio traf
        val aTraf = parseBoxes(bytes, moofChildren[2].offset + 8, moofChildren[2].end)
        assertEquals(listOf("tfhd", "tfdt", "trun"), aTraf.map { it.type })
        assertEquals(2, aTraf[0].readU32(12)) // track 2
        assertEquals(expectedAudioTfdt, aTraf[1].readU64(12))

        val aTrun = aTraf[2]
        assertEquals(audioSamples.size, aTrun.readU32(12))
        val aDataOffset = aTrun.readU32(16)
        assertEquals(cursor, moof.offset + aDataOffset)

        for (i in audioSamples.indices) {
            val entryOffset = 20 + i * 8
            assertEquals(audioSamples[i].durationTicks, aTrun.readU32(entryOffset))
            val sampleSize = aTrun.readU32(entryOffset + 4)
            assertEquals(audioSamples[i].rawAacData.size, sampleSize)
            assertArrayEquals(audioSamples[i].rawAacData, bytes.copyOfRange(cursor, cursor + sampleSize))
            cursor += sampleSize
        }
        assertEquals(mdat.end, cursor)
    }

    private class Mp4Box(val data: ByteArray, val offset: Int, val size: Int, val type: String) {
        val end: Int get() = offset + size
        fun readU8(rel: Int): Int = data[offset + rel].toInt() and 0xFF
        fun readU16(rel: Int): Int = (readU8(rel) shl 8) or readU8(rel + 1)
        fun readU32(rel: Int): Int = (readU8(rel) shl 24) or (readU8(rel + 1) shl 16) or (readU8(rel + 2) shl 8) or readU8(rel + 3)
        fun readU64(rel: Int): Long = (readU32(rel).toLong() shl 32) or (readU32(rel + 4).toLong() and 0xFFFFFFFFL)
        fun readFourCc(rel: Int): String = String(data, offset + rel, 4, Charsets.US_ASCII)
    }

    private fun parseBoxes(data: ByteArray, from: Int = 0, to: Int = data.size): List<Mp4Box> {
        val boxes = mutableListOf<Mp4Box>()
        var pos = from
        while (pos + 8 <= to) {
            val size = ((data[pos].toInt() and 0xFF) shl 24) or
                ((data[pos + 1].toInt() and 0xFF) shl 16) or
                ((data[pos + 2].toInt() and 0xFF) shl 8) or
                (data[pos + 3].toInt() and 0xFF)
            assertTrue("invalid box size $size at $pos", size >= 8 && pos + size <= to)
            val type = String(data, pos + 4, 4, Charsets.US_ASCII)
            boxes += Mp4Box(data, pos, size, type)
            pos += size
        }
        assertEquals(to, pos)
        return boxes
    }

    private fun containsSubarray(haystack: ByteArray, needle: ByteArray): Boolean {
        for (i in 0..(haystack.size - needle.size)) {
            if (haystack.copyOfRange(i, i + needle.size).contentEquals(needle)) return true
        }
        return false
    }
}
