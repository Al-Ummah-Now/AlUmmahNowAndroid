package net.alummahnow.feature.studio.live

import java.io.ByteArrayOutputStream

/**
 * Pure-Kotlin ISO/IEC 14496-12 + CMAF fragmented MP4 muxer for HLS (`init.mp4` + `seg_<n>.m4s`).
 *
 * Track 1 is H.264 (`avc1` / `avcC`, timescale 90 000); track 2 is AAC-LC (`mp4a` / `esds`, timescale 48 000).
 * Every segment opens with a video key frame and uses 64-bit `tfdt` + `default-base-is-moof` so players and
 * VOD concatenation see an exact timeline.
 */
internal object Fmp4Muxer {
    const val VIDEO_TRACK_ID = 1
    const val AUDIO_TRACK_ID = 2
    const val VIDEO_TIMESCALE = 90_000
    const val AUDIO_TIMESCALE = LiveFormat.AUDIO_SAMPLE_RATE
    const val DEFAULT_VIDEO_FRAME_DURATION = VIDEO_TIMESCALE / LiveFormat.FRAMES_PER_SECOND
    const val AAC_FRAME_SAMPLES = 1_024

    // ISO/IEC 14496-12 sample flags:
    // Key frame: sample_depends_on=2 (does not depend on others), sample_is_non_sync_sample=0.
    const val VIDEO_SYNC_FLAGS = 0x02000000

    // Non-key frame: sample_depends_on=1 (depends on others), sample_is_non_sync_sample=1.
    const val VIDEO_NON_SYNC_FLAGS = 0x01010000
    const val AUDIO_SYNC_FLAGS = 0x02000000

    private const val NALU_SPS = 7
    private const val NALU_PPS = 8
    private const val NALU_AUD = 9

    data class VideoConfig(
        val width: Int,
        val height: Int,
        val sps: List<ByteArray>,
        val pps: List<ByteArray>
    )

    data class AudioConfig(
        val sampleRate: Int = AUDIO_TIMESCALE,
        val channels: Int = LiveFormat.AUDIO_CHANNELS,
        val bitrate: Int = LiveFormat.AUDIO_BITRATE,
        val audioSpecificConfig: ByteArray
    )

    data class EncodedVideoSample(
        /** AVCC length-prefixed NALU bytes (no Annex-B start codes, no inline SPS/PPS). */
        val avccData: ByteArray,
        val durationTicks: Int,
        val isSync: Boolean
    )

    data class EncodedAudioSample(
        /** Raw AAC access unit bytes (no ADTS header). */
        val rawAacData: ByteArray,
        val durationTicks: Int = AAC_FRAME_SAMPLES
    )

    /** Splits Annex-B (`00 00 00 01` or `00 00 01`) byte stream into raw NALU payloads without start codes. */
    fun splitAnnexBNalus(bytes: ByteArray): List<ByteArray> {
        val starts = mutableListOf<Pair<Int, Int>>()
        var i = 0
        while (i + 2 < bytes.size) {
            val codeLen = annexBStartCodeLength(bytes, i)
            if (codeLen > 0) {
                starts += i to (i + codeLen)
                i += codeLen
            } else {
                i += 1
            }
        }
        if (starts.isEmpty()) {
            return if (bytes.isEmpty()) emptyList() else listOf(bytes.copyOf())
        }
        return starts.mapIndexedNotNull { idx, (_, payloadStart) ->
            val payloadEnd = if (idx + 1 < starts.size) starts[idx + 1].first else bytes.size
            if (payloadEnd > payloadStart) bytes.copyOfRange(payloadStart, payloadEnd) else null
        }
    }

    private fun annexBStartCodeLength(bytes: ByteArray, index: Int): Int {
        if (bytes[index].toInt() != 0 || bytes[index + 1].toInt() != 0) return 0
        if (bytes[index + 2].toInt() == 1) return 3
        val isFourByte = index + 3 < bytes.size && bytes[index + 2].toInt() == 0 && bytes[index + 3].toInt() == 1
        return if (isFourByte) 4 else 0
    }

    /** Extracts raw SPS and PPS NALUs from MediaCodec `csd-0` (and optional `csd-1`). */
    fun extractSpsPps(csd0: ByteArray, csd1: ByteArray? = null): Pair<List<ByteArray>, List<ByteArray>> {
        val all = splitAnnexBNalus(csd0) + (csd1?.let(::splitAnnexBNalus).orEmpty())
        val sps = all.filter { it.isNotEmpty() && (it[0].toInt() and 0x1F) == NALU_SPS }
        val pps = all.filter { it.isNotEmpty() && (it[0].toInt() and 0x1F) == NALU_PPS }
        return sps to pps
    }

    /**
     * Converts Annex-B access unit bytes to 4-byte length-prefixed AVCC bytes for `avc1` `mdat`.
     * Strips inline SPS, PPS, and AUD NALUs because `avc1` stores parameter sets only in `avcC`.
     */
    fun annexBToAvcc(annexB: ByteArray): ByteArray {
        val nalus = splitAnnexBNalus(annexB).filter { nalu ->
            if (nalu.isEmpty()) return@filter false
            val type = nalu[0].toInt() and 0x1F
            type != NALU_SPS && type != NALU_PPS && type != NALU_AUD
        }
        val out = ByteArrayOutputStream(annexB.size + nalus.size * 4)
        for (nalu in nalus) {
            out.writeU32(nalu.size)
            out.write(nalu)
        }
        return out.toByteArray()
    }

    /** Builds `init.mp4` (`ftyp` + `moov`). */
    fun buildInitSegment(video: VideoConfig, audio: AudioConfig): ByteArray {
        require(video.sps.isNotEmpty() && video.sps.first().size >= 4) { "valid SPS required for avcC" }
        require(video.pps.isNotEmpty()) { "valid PPS required for avcC" }
        require(audio.audioSpecificConfig.isNotEmpty()) { "AudioSpecificConfig required for esds" }

        val out = ByteArrayOutputStream(1024)
        out.write(buildFtyp())
        out.write(buildMoov(video, audio))
        return out.toByteArray()
    }

    /** Builds one CMAF media segment `seg_<n>.m4s` (`styp` + `moof` + `mdat`). */
    fun buildMediaSegment(
        sequenceNumber: Int,
        videoBaseDecodeTime: Long,
        videoSamples: List<EncodedVideoSample>,
        audioBaseDecodeTime: Long,
        audioSamples: List<EncodedAudioSample>
    ): ByteArray {
        require(videoSamples.isNotEmpty()) { "media segment requires at least one video sample" }

        val videoBytesTotal = videoSamples.sumOf { it.avccData.size }
        val audioBytesTotal = audioSamples.sumOf { it.rawAacData.size }
        val mdatSize = 8 + videoBytesTotal + audioBytesTotal

        val mfhd = buildMfhd(sequenceNumber)
        // Compute moof size first with placeholder offsets (0), then rebuild truns with exact offsets.
        val videoTrafPlaceholder = buildVideoTraf(videoBaseDecodeTime, videoSamples, dataOffset = 0)
        val audioTrafPlaceholder = if (audioSamples.isNotEmpty()) {
            buildAudioTraf(audioBaseDecodeTime, audioSamples, dataOffset = 0)
        } else {
            ByteArray(0)
        }
        val moofSize = 8 + mfhd.size + videoTrafPlaceholder.size + audioTrafPlaceholder.size
        val videoDataOffset = moofSize + 8
        val audioDataOffset = moofSize + 8 + videoBytesTotal

        val videoTraf = buildVideoTraf(videoBaseDecodeTime, videoSamples, videoDataOffset)
        val audioTraf = if (audioSamples.isNotEmpty()) {
            buildAudioTraf(audioBaseDecodeTime, audioSamples, audioDataOffset)
        } else {
            ByteArray(0)
        }
        val moof = box("moof") {
            write(mfhd)
            write(videoTraf)
            if (audioTraf.isNotEmpty()) write(audioTraf)
        }

        val styp = buildStyp()
        val out = ByteArrayOutputStream(styp.size + moof.size + mdatSize)
        out.write(styp)
        out.write(moof)
        out.writeU32(mdatSize)
        out.writeFourCc("mdat")
        for (sample in videoSamples) out.write(sample.avccData)
        for (sample in audioSamples) out.write(sample.rawAacData)
        return out.toByteArray()
    }

    private fun buildFtyp(): ByteArray = box("ftyp") {
        writeFourCc("isom")
        writeU32(0x00000200)
        writeFourCc("isom")
        writeFourCc("iso6")
        writeFourCc("cmfc")
        writeFourCc("mp41")
    }

    private fun buildStyp(): ByteArray = box("styp") {
        writeFourCc("msdh")
        writeU32(0)
        writeFourCc("msdh")
        writeFourCc("msix")
        writeFourCc("cmfs")
    }

    private fun buildMoov(video: VideoConfig, audio: AudioConfig): ByteArray = box("moov") {
        write(buildMvhd())
        write(buildVideoTrack(video))
        write(buildAudioTrack(audio))
        write(buildMvex())
    }

    private fun buildMvhd(): ByteArray = fullBox("mvhd", version = 0, flags = 0) {
        writeU32(0) // creation_time
        writeU32(0) // modification_time
        writeU32(VIDEO_TIMESCALE)
        writeU32(0) // duration (fragmented)
        writeU32(0x00010000) // rate 1.0
        writeU16(0x0100) // volume 1.0
        writeZeros(10) // reserved
        writeIdentityMatrix()
        writeZeros(24) // pre_defined
        writeU32(3) // next_track_ID
    }

    private fun buildVideoTrack(video: VideoConfig): ByteArray = box("trak") {
        write(buildTkhd(VIDEO_TRACK_ID, volume = 0, width = video.width, height = video.height))
        write(
            box("mdia") {
                write(buildMdhd(VIDEO_TIMESCALE))
                write(buildHdlr("vide", "VideoHandler"))
                write(
                    box("minf") {
                        write(fullBox("vmhd", version = 0, flags = 1) { writeZeros(8) })
                        write(buildDinf())
                        write(buildVideoStbl(video))
                    }
                )
            }
        )
    }

    private fun buildAudioTrack(audio: AudioConfig): ByteArray = box("trak") {
        write(buildTkhd(AUDIO_TRACK_ID, volume = 0x0100, width = 0, height = 0))
        write(
            box("mdia") {
                write(buildMdhd(audio.sampleRate))
                write(buildHdlr("soun", "SoundHandler"))
                write(
                    box("minf") {
                        write(fullBox("smhd", version = 0, flags = 0) { writeZeros(4) })
                        write(buildDinf())
                        write(buildAudioStbl(audio))
                    }
                )
            }
        )
    }

    private fun buildTkhd(trackId: Int, volume: Int, width: Int, height: Int): ByteArray =
        fullBox("tkhd", version = 0, flags = 0x000003) {
            writeU32(0) // creation_time
            writeU32(0) // modification_time
            writeU32(trackId)
            writeU32(0) // reserved
            writeU32(0) // duration
            writeZeros(8) // reserved
            writeU16(0) // layer
            writeU16(0) // alternate_group
            writeU16(volume)
            writeU16(0) // reserved
            writeIdentityMatrix()
            writeU32(width shl 16)
            writeU32(height shl 16)
        }

    private fun buildMdhd(timescale: Int): ByteArray = fullBox("mdhd", version = 0, flags = 0) {
        writeU32(0) // creation_time
        writeU32(0) // modification_time
        writeU32(timescale)
        writeU32(0) // duration
        writeU16(0x55C4) // language "und"
        writeU16(0) // pre_defined
    }

    private fun buildHdlr(handlerType: String, name: String): ByteArray = fullBox("hdlr", version = 0, flags = 0) {
        writeU32(0) // pre_defined
        writeFourCc(handlerType)
        writeZeros(12) // reserved
        write(name.toByteArray(Charsets.US_ASCII))
        write(0) // null terminator
    }

    private fun buildDinf(): ByteArray = box("dinf") {
        write(
            fullBox("dref", version = 0, flags = 0) {
                writeU32(1) // entry_count
                write(fullBox("url ", version = 0, flags = 1) {})
            }
        )
    }

    private fun buildVideoStbl(video: VideoConfig): ByteArray = box("stbl") {
        write(
            fullBox("stsd", version = 0, flags = 0) {
                writeU32(1) // entry_count
                write(buildAvc1(video))
            }
        )
        writeEmptySampleTables()
    }

    private fun buildAvc1(video: VideoConfig): ByteArray = box("avc1") {
        writeZeros(6) // reserved
        writeU16(1) // data_reference_index
        writeZeros(16) // pre_defined + reserved
        writeU16(video.width)
        writeU16(video.height)
        writeU32(0x00480000) // horizresolution 72 dpi
        writeU32(0x00480000) // vertresolution 72 dpi
        writeU32(0) // reserved
        writeU16(1) // frame_count
        writeZeros(32) // compressorname
        writeU16(0x0018) // depth
        writeU16(0xFFFF) // pre_defined (-1)
        write(buildAvcC(video.sps, video.pps))
        write(buildColrBt709())
    }

    private fun buildAvcC(spsList: List<ByteArray>, ppsList: List<ByteArray>): ByteArray = box("avcC") {
        val firstSps = spsList.first()
        write(1) // configurationVersion
        write(firstSps[1].toInt() and 0xFF) // AVCProfileIndication
        write(firstSps[2].toInt() and 0xFF) // profile_compatibility
        write(firstSps[3].toInt() and 0xFF) // AVCLevelIndication
        write(0xFF) // lengthSizeMinusOne = 3 (4-byte NALU lengths)
        write(0xE0 or (spsList.size and 0x1F))
        for (sps in spsList) {
            writeU16(sps.size)
            write(sps)
        }
        write(ppsList.size and 0xFF)
        for (pps in ppsList) {
            writeU16(pps.size)
            write(pps)
        }
    }

    private fun buildColrBt709(): ByteArray = box("colr") {
        writeFourCc("nclx")
        writeU16(1) // BT.709 primaries
        writeU16(1) // BT.709 transfer
        writeU16(1) // BT.709 matrix
        write(0) // limited range
    }

    private fun buildAudioStbl(audio: AudioConfig): ByteArray = box("stbl") {
        write(
            fullBox("stsd", version = 0, flags = 0) {
                writeU32(1) // entry_count
                write(buildMp4a(audio))
            }
        )
        writeEmptySampleTables()
    }

    private fun buildMp4a(audio: AudioConfig): ByteArray = box("mp4a") {
        writeZeros(6) // reserved
        writeU16(1) // data_reference_index
        writeZeros(8) // reserved
        writeU16(audio.channels)
        writeU16(16) // sampleSize
        writeZeros(4) // pre_defined + reserved
        writeU32(audio.sampleRate shl 16)
        write(buildEsds(audio))
    }

    private fun buildEsds(audio: AudioConfig): ByteArray = fullBox("esds", version = 0, flags = 0) {
        val asc = audio.audioSpecificConfig
        val decSpecificInfo = descriptor(0x05) { write(asc) }
        val decConfig = descriptor(0x04) {
            write(0x40) // MPEG-4 Audio
            write(0x15) // AudioStream (0x05 << 2 | 1)
            write(0)
            write(0)
            write(0) // bufferSizeDB
            writeU32(audio.bitrate)
            writeU32(audio.bitrate)
            write(decSpecificInfo)
        }
        val slConfig = descriptor(0x06) { write(0x02) }
        val esDesc = descriptor(0x03) {
            writeU16(AUDIO_TRACK_ID)
            write(0x00) // flags
            write(decConfig)
            write(slConfig)
        }
        write(esDesc)
    }

    private fun ByteArrayOutputStream.writeEmptySampleTables() {
        write(fullBox("stts", version = 0, flags = 0) { writeU32(0) })
        write(fullBox("stsc", version = 0, flags = 0) { writeU32(0) })
        write(
            fullBox("stsz", version = 0, flags = 0) {
                writeU32(0)
                writeU32(0)
            }
        )
        write(fullBox("stco", version = 0, flags = 0) { writeU32(0) })
    }

    private fun buildMvex(): ByteArray = box("mvex") {
        write(buildTrex(VIDEO_TRACK_ID, DEFAULT_VIDEO_FRAME_DURATION, VIDEO_NON_SYNC_FLAGS))
        write(buildTrex(AUDIO_TRACK_ID, AAC_FRAME_SAMPLES, AUDIO_SYNC_FLAGS))
    }

    private fun buildTrex(trackId: Int, defaultDuration: Int, defaultFlags: Int): ByteArray =
        fullBox("trex", version = 0, flags = 0) {
            writeU32(trackId)
            writeU32(1) // default_sample_description_index
            writeU32(defaultDuration)
            writeU32(0) // default_sample_size
            writeU32(defaultFlags)
        }

    private fun buildMfhd(sequenceNumber: Int): ByteArray = fullBox("mfhd", version = 0, flags = 0) {
        writeU32(sequenceNumber)
    }

    private fun buildVideoTraf(
        baseDecodeTime: Long,
        samples: List<EncodedVideoSample>,
        dataOffset: Int
    ): ByteArray = box("traf") {
        // tfhd flags: default-base-is-moof (0x020000)
        write(fullBox("tfhd", version = 0, flags = 0x020000) { writeU32(VIDEO_TRACK_ID) })
        // tfdt version 1 (64-bit baseMediaDecodeTime)
        write(fullBox("tfdt", version = 1, flags = 0) { writeU64(baseDecodeTime) })
        // trun flags: data-offset-present (0x001) | sample-duration (0x100) | sample-size (0x200) | sample-flags (0x400)
        write(
            fullBox("trun", version = 0, flags = 0x000701) {
                writeU32(samples.size)
                writeU32(dataOffset)
                for (sample in samples) {
                    writeU32(sample.durationTicks)
                    writeU32(sample.avccData.size)
                    writeU32(if (sample.isSync) VIDEO_SYNC_FLAGS else VIDEO_NON_SYNC_FLAGS)
                }
            }
        )
    }

    private fun buildAudioTraf(
        baseDecodeTime: Long,
        samples: List<EncodedAudioSample>,
        dataOffset: Int
    ): ByteArray = box("traf") {
        // tfhd flags: default-base-is-moof (0x020000)
        write(fullBox("tfhd", version = 0, flags = 0x020000) { writeU32(AUDIO_TRACK_ID) })
        // tfdt version 1 (64-bit baseMediaDecodeTime)
        write(fullBox("tfdt", version = 1, flags = 0) { writeU64(baseDecodeTime) })
        // trun flags: data-offset-present (0x001) | sample-duration (0x100) | sample-size (0x200)
        write(
            fullBox("trun", version = 0, flags = 0x000301) {
                writeU32(samples.size)
                writeU32(dataOffset)
                for (sample in samples) {
                    writeU32(sample.durationTicks)
                    writeU32(sample.rawAacData.size)
                }
            }
        )
    }

    private fun descriptor(tag: Int, body: ByteArrayOutputStream.() -> Unit): ByteArray {
        val payload = ByteArrayOutputStream().apply(body).toByteArray()
        val out = ByteArrayOutputStream(payload.size + 5)
        out.write(tag)
        writeDescriptorLength(out, payload.size)
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeDescriptorLength(out: ByteArrayOutputStream, length: Int) {
        if (length < 0x80) {
            out.write(length)
        } else {
            out.write(((length ushr 7) and 0x7F) or 0x80)
            out.write(length and 0x7F)
        }
    }

    private fun box(type: String, body: ByteArrayOutputStream.() -> Unit): ByteArray {
        val payload = ByteArrayOutputStream().apply(body).toByteArray()
        val out = ByteArrayOutputStream(8 + payload.size)
        out.writeU32(8 + payload.size)
        out.writeFourCc(type)
        out.write(payload)
        return out.toByteArray()
    }

    private fun fullBox(type: String, version: Int, flags: Int, body: ByteArrayOutputStream.() -> Unit): ByteArray =
        box(type) {
            write(version and 0xFF)
            write((flags ushr 16) and 0xFF)
            write((flags ushr 8) and 0xFF)
            write(flags and 0xFF)
            body()
        }

    private fun ByteArrayOutputStream.writeFourCc(code: String) {
        require(code.length == 4) { "fourcc must be 4 chars: $code" }
        for (i in 0 until 4) write(code[i].code and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU16(value: Int) {
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU32(value: Int) {
        write((value ushr 24) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 8) and 0xFF)
        write(value and 0xFF)
    }

    private fun ByteArrayOutputStream.writeU64(value: Long) {
        writeU32((value ushr 32).toInt())
        writeU32((value and 0xFFFFFFFFL).toInt())
    }

    private fun ByteArrayOutputStream.writeZeros(count: Int) {
        repeat(count) { write(0) }
    }

    private fun ByteArrayOutputStream.writeIdentityMatrix() {
        writeU32(0x00010000)
        writeU32(0)
        writeU32(0)
        writeU32(0)
        writeU32(0x00010000)
        writeU32(0)
        writeU32(0)
        writeU32(0)
        writeU32(0x40000000)
    }
}
