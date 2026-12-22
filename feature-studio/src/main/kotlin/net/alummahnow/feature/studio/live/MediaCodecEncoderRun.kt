package net.alummahnow.feature.studio.live

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * One hardware encoder run using Android [MediaCodec] (H.264 Main Level 3.1 + AAC-LC 48 kHz stereo) packaged by
 * [Fmp4Muxer]. Every run configures identical codec parameters so its `init_<n>.mp4` is interchangeable with earlier
 * runs in the server's VOD recording.
 */
internal class MediaCodecEncoderRun(
    private val format: LiveFormat,
    initialBitrate: Int,
    private val onEvent: (LiveEncoderRunEvent) -> Unit,
    private val nowEpochMs: () -> Long = System::currentTimeMillis
) : LiveEncoderRun {

    private data class BufferedVideo(
        val avccData: ByteArray,
        val ptsUs: Long,
        val isSync: Boolean,
        val requestedBitrate: Int
    )

    private data class BufferedAudio(
        val rawAacData: ByteArray,
        val ptsUs: Long
    )

    private var bitrate = initialBitrate
    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var videoConfig: Fmp4Muxer.VideoConfig? = null
    private var audioConfig: Fmp4Muxer.AudioConfig? = null
    private var initEmitted = false
    private var hasFailed = false

    private var anchorVideoNs: Long? = null
    private var anchorEpochMs: Long = 0L
    private var lastKeyRequestUs: Long? = null
    private var audioWrittenSamples: Long = 0L
    private var audioOutputPacketCount: Long = 0L

    private var sequenceNumber = 1
    private var videoBaseDecodeTime = 0L
    private var audioBaseDecodeTime = 0L

    private val currentVideo = mutableListOf<BufferedVideo>()
    private val pendingAudio = ArrayDeque<BufferedAudio>()
    private var currentSegmentBitrate = initialBitrate

    @Suppress("TooGenericExceptionCaught") // Hardware MediaCodec errors vary by vendor; any failure triggers a clean restart.
    override fun appendVideo(frame: LiveVideoFrame) {
        if (hasFailed) return
        try {
            ensureCodecsStarted()
            if (anchorVideoNs == null) {
                anchorVideoNs = frame.timestampNs
                anchorEpochMs = nowEpochMs()
            }
            val ptsUs = maxOf(0L, (frame.timestampNs - anchorVideoNs!!) / 1_000L)
            val codec = videoCodec ?: return

            // Request a key frame on the first frame and every ~2 s (half a frame early covers camera jitter).
            val isKeyDue = lastKeyRequestUs?.let { (ptsUs - it) >= KEYFRAME_INTERVAL_US } ?: true
            if (isKeyDue) {
                lastKeyRequestUs = ptsUs
                val syncParams = Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }
                codec.setParameters(syncParams)
            }

            // A late or silent microphone must not stall or starve the audio track.
            fillSilenceUntilUs(ptsUs - AUDIO_LAG_TOLERANCE_US)

            val inputIndex = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (inputIndex >= 0) {
                val inputImage = codec.getInputImage(inputIndex)
                val size = if (inputImage != null) {
                    writeFittedYuvToImage(frame, inputImage, format.width, format.height)
                    format.width * format.height * 3 / 2
                } else {
                    val buf = codec.getInputBuffer(inputIndex)
                    if (buf != null) writeFittedYuvToNv12(frame, buf, format.width, format.height) else 0
                }
                codec.queueInputBuffer(inputIndex, 0, size, ptsUs, 0)
            } else {
                onEvent(LiveEncoderRunEvent.DroppedFrame)
            }
            drainVideo(endOfStream = false)
            drainAudio(endOfStream = false)
        } catch (error: Exception) {
            fail("video encode: ${error.javaClass.simpleName}")
        }
    }

    @Suppress("TooGenericExceptionCaught") // Hardware MediaCodec errors vary by vendor; any failure triggers a clean restart.
    override fun appendAudio(frame: LiveAudioFrame, muted: Boolean) {
        if (hasFailed) return
        val anchorNs = anchorVideoNs ?: return
        try {
            ensureCodecsStarted()
            val stereo48k = toStereo48k(frame)
            if (stereo48k.isEmpty()) return
            val frameCount = stereo48k.size / LiveFormat.AUDIO_CHANNELS
            val offsetUs = (frame.timestampNs - anchorNs) / 1_000L
            val targetSample = (offsetUs * LiveFormat.AUDIO_SAMPLE_RATE) / 1_000_000L
            val diff = targetSample - audioWrittenSamples
            var skipFrames = 0
            if (abs(diff) > AUDIO_DRIFT_TOLERANCE_SAMPLES) {
                if (diff > 0) {
                    encodeSilenceFrames(diff.toInt())
                } else {
                    skipFrames = minOf((-diff).toInt(), frameCount)
                }
            }
            val remaining = frameCount - skipFrames
            if (remaining <= 0) return
            if (muted) {
                encodeSilenceFrames(remaining)
            } else {
                val startIdx = skipFrames * LiveFormat.AUDIO_CHANNELS
                queuePcmToAudioCodec(stereo48k, startIdx, remaining * LiveFormat.AUDIO_CHANNELS)
            }
            drainAudio(endOfStream = false)
        } catch (error: Exception) {
            fail("audio encode: ${error.javaClass.simpleName}")
        }
    }

    override fun setBitrate(bitrate: Int) {
        this.bitrate = bitrate
        val codec = videoCodec ?: return
        if (hasFailed) return
        runCatching {
            val params = Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrate) }
            codec.setParameters(params)
        }
    }

    override fun finish() {
        try {
            if (!hasFailed && videoCodec != null) {
                signalEosAndDrain()
                flushSegment(nextKeyPtsUs = null)
            }
        } catch (_: Exception) {
            // Closing: discard partial resources cleanly.
        } finally {
            releaseCodecs()
        }
    }

    private fun ensureCodecsStarted() {
        if (videoCodec == null) videoCodec = startVideoCodec()
        if (audioCodec == null) audioCodec = startAudioCodec()
    }

    private fun startVideoCodec(): MediaCodec {
        val mediaFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, format.width, format.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            setInteger(MediaFormat.KEY_FRAME_RATE, LiveFormat.FRAMES_PER_SECOND)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, LiveFormat.SEGMENT_SECONDS.toInt())
            setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileMain)
            setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_OPERATING_RATE, LiveFormat.FRAMES_PER_SECOND)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        return codec
    }

    private fun startAudioCodec(): MediaCodec {
        val mediaFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            LiveFormat.AUDIO_SAMPLE_RATE,
            LiveFormat.AUDIO_CHANNELS
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, LiveFormat.AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, AUDIO_MAX_INPUT_BYTES)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        return codec
    }

    private fun signalEosAndDrain() {
        videoCodec?.let { codec ->
            val idx = codec.dequeueInputBuffer(EOS_TIMEOUT_US)
            if (idx >= 0) codec.queueInputBuffer(idx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drainVideo(endOfStream = true)
        }
        audioCodec?.let { codec ->
            val idx = codec.dequeueInputBuffer(EOS_TIMEOUT_US)
            if (idx >= 0) codec.queueInputBuffer(idx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drainAudio(endOfStream = true)
        }
    }

    private fun drainVideo(endOfStream: Boolean) {
        val codec = videoCodec ?: return
        val info = MediaCodec.BufferInfo()
        val timeout = if (endOfStream) EOS_TIMEOUT_US else 0L
        while (!hasFailed) {
            val outIndex = codec.dequeueOutputBuffer(info, timeout)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> handleVideoFormat(codec.outputFormat)
                outIndex >= 0 -> {
                    val data = copyOutputBytes(codec, outIndex, info)
                    codec.releaseOutputBuffer(outIndex, false)
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (isConfig && data.isNotEmpty()) {
                        updateVideoConfigFromBytes(data)
                    } else if (data.isNotEmpty()) {
                        onEncodedVideoSample(data, info.presentationTimeUs, (info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0)
                    }
                    if (isEos) return
                }
            }
        }
    }

    private fun drainAudio(endOfStream: Boolean) {
        val codec = audioCodec ?: return
        val info = MediaCodec.BufferInfo()
        val timeout = if (endOfStream) EOS_TIMEOUT_US else 0L
        while (!hasFailed) {
            val outIndex = codec.dequeueOutputBuffer(info, timeout)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> handleAudioFormat(codec.outputFormat)
                outIndex >= 0 -> {
                    val data = copyOutputBytes(codec, outIndex, info)
                    codec.releaseOutputBuffer(outIndex, false)
                    val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    val isEos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                    if (isConfig && data.isNotEmpty()) {
                        if (audioConfig == null) {
                            audioConfig = Fmp4Muxer.AudioConfig(audioSpecificConfig = data)
                            maybeEmitInit()
                        }
                    } else if (data.isNotEmpty()) {
                        val ptsUs = (audioOutputPacketCount * Fmp4Muxer.AAC_FRAME_SAMPLES * 1_000_000L) /
                            LiveFormat.AUDIO_SAMPLE_RATE
                        audioOutputPacketCount += 1L
                        pendingAudio.addLast(BufferedAudio(data, ptsUs))
                    }
                    if (isEos) return
                }
            }
        }
    }

    private fun handleVideoFormat(mediaFormat: MediaFormat) {
        val csd0 = mediaFormat.getByteBuffer("csd-0")?.toByteArray() ?: return
        val csd1 = mediaFormat.getByteBuffer("csd-1")?.toByteArray()
        val (sps, pps) = Fmp4Muxer.extractSpsPps(csd0, csd1)
        if (sps.isEmpty() || pps.isEmpty()) return
        val next = Fmp4Muxer.VideoConfig(format.width, format.height, sps, pps)
        val existing = videoConfig
        if (existing != null && !sameVideoConfig(existing, next)) {
            fail("video codec parameters changed mid-run")
            return
        }
        videoConfig = next
        maybeEmitInit()
    }

    private fun updateVideoConfigFromBytes(configBytes: ByteArray) {
        val (sps, pps) = Fmp4Muxer.extractSpsPps(configBytes)
        if (sps.isEmpty() || pps.isEmpty()) return
        if (videoConfig == null) {
            videoConfig = Fmp4Muxer.VideoConfig(format.width, format.height, sps, pps)
            maybeEmitInit()
        }
    }

    private fun handleAudioFormat(mediaFormat: MediaFormat) {
        val csd0 = mediaFormat.getByteBuffer("csd-0")?.toByteArray() ?: return
        if (csd0.isEmpty()) return
        if (audioConfig == null) {
            audioConfig = Fmp4Muxer.AudioConfig(audioSpecificConfig = csd0)
            maybeEmitInit()
        }
    }

    private fun maybeEmitInit() {
        if (initEmitted) return
        val video = videoConfig ?: return
        val audio = audioConfig ?: return
        initEmitted = true
        onEvent(LiveEncoderRunEvent.Initialization(Fmp4Muxer.buildInitSegment(video, audio)))
    }

    private fun onEncodedVideoSample(annexB: ByteArray, ptsUs: Long, isSync: Boolean) {
        val avcc = Fmp4Muxer.annexBToAvcc(annexB)
        if (avcc.isEmpty()) return
        if (!initEmitted) {
            // Wait until both codec configs arrive, dropping leading non-sync frames if any.
            if (!isSync && currentVideo.isEmpty()) return
        }
        if (isSync && currentVideo.isNotEmpty()) {
            val elapsedUs = ptsUs - currentVideo.first().ptsUs
            if (elapsedUs >= MIN_SEGMENT_US) {
                flushSegment(nextKeyPtsUs = ptsUs)
            }
        }
        if (currentVideo.isEmpty()) {
            if (!isSync) return
            currentSegmentBitrate = bitrate
        }
        currentVideo += BufferedVideo(avcc, ptsUs, isSync, bitrate)
    }

    private fun flushSegment(nextKeyPtsUs: Long?) {
        if (!initEmitted || currentVideo.isEmpty()) return
        val videoSamples = ArrayList<Fmp4Muxer.EncodedVideoSample>(currentVideo.size)
        var totalVideoTicks = 0L
        for (i in currentVideo.indices) {
            val sample = currentVideo[i]
            val nextPtsUs = when {
                i + 1 < currentVideo.size -> currentVideo[i + 1].ptsUs
                nextKeyPtsUs != null -> nextKeyPtsUs
                else -> sample.ptsUs + FRAME_DURATION_US
            }
            val deltaTicks = (((nextPtsUs - sample.ptsUs) * Fmp4Muxer.VIDEO_TIMESCALE) / 1_000_000L)
                .coerceAtLeast(1L)
                .toInt()
            totalVideoTicks += deltaTicks
            videoSamples += Fmp4Muxer.EncodedVideoSample(sample.avccData, deltaTicks, sample.isSync)
        }

        val cutPtsUs = nextKeyPtsUs ?: (currentVideo.last().ptsUs + FRAME_DURATION_US)
        val audioSamples = mutableListOf<Fmp4Muxer.EncodedAudioSample>()
        while (pendingAudio.isNotEmpty() && pendingAudio.first().ptsUs < cutPtsUs) {
            val pkt = pendingAudio.removeFirst()
            audioSamples += Fmp4Muxer.EncodedAudioSample(pkt.rawAacData)
        }

        val segmentBytes = Fmp4Muxer.buildMediaSegment(
            sequenceNumber = sequenceNumber,
            videoBaseDecodeTime = videoBaseDecodeTime,
            videoSamples = videoSamples,
            audioBaseDecodeTime = audioBaseDecodeTime,
            audioSamples = audioSamples
        )
        val startUs = currentVideo.first().ptsUs
        val durationSeconds = totalVideoTicks.toDouble() / Fmp4Muxer.VIDEO_TIMESCALE.toDouble()
        val segmentEpochMs = anchorEpochMs + (startUs / 1_000L)
        val segBitrate = currentSegmentBitrate

        sequenceNumber += 1
        videoBaseDecodeTime += totalVideoTicks
        audioBaseDecodeTime += audioSamples.size.toLong() * Fmp4Muxer.AAC_FRAME_SAMPLES
        currentVideo.clear()

        onEvent(LiveEncoderRunEvent.Segment(segmentBytes, durationSeconds, segmentEpochMs, segBitrate))
    }

    private fun fillSilenceUntilUs(targetUs: Long) {
        if (targetUs <= 0L) return
        val targetSamples = (targetUs * LiveFormat.AUDIO_SAMPLE_RATE) / 1_000_000L
        val missing = (targetSamples - audioWrittenSamples).toInt()
        if (missing > 0) encodeSilenceFrames(missing)
    }

    private fun encodeSilenceFrames(frameCount: Int) {
        var remaining = frameCount
        val chunkFrames = Fmp4Muxer.AAC_FRAME_SAMPLES
        val silence = ShortArray(chunkFrames * LiveFormat.AUDIO_CHANNELS)
        while (remaining > 0) {
            val take = minOf(remaining, chunkFrames)
            queuePcmToAudioCodec(silence, 0, take * LiveFormat.AUDIO_CHANNELS)
            remaining -= take
        }
    }

    private fun queuePcmToAudioCodec(samples: ShortArray, offset: Int, count: Int) {
        val codec = audioCodec ?: return
        var pos = offset
        val end = offset + count
        var active = true
        while (pos < end && active) {
            val idx = codec.dequeueInputBuffer(CODEC_TIMEOUT_US)
            val buf = if (idx >= 0) codec.getInputBuffer(idx) else null
            if (buf == null) {
                drainAudio(endOfStream = false)
                active = false
            } else {
                buf.clear()
                val toWrite = minOf(end - pos, buf.remaining() / 2)
                for (i in 0 until toWrite) {
                    val s = samples[pos + i].toInt()
                    buf.put((s and 0xFF).toByte())
                    buf.put(((s ushr 8) and 0xFF).toByte())
                }
                val ptsUs = (audioWrittenSamples * 1_000_000L) / LiveFormat.AUDIO_SAMPLE_RATE
                audioWrittenSamples += (toWrite / LiveFormat.AUDIO_CHANNELS).toLong()
                codec.queueInputBuffer(idx, 0, toWrite * 2, ptsUs, 0)
                pos += toWrite
            }
        }
    }

    private fun fail(reason: String) {
        if (hasFailed) return
        hasFailed = true
        releaseCodecs()
        onEvent(LiveEncoderRunEvent.Failed(reason))
    }

    private fun releaseCodecs() {
        runCatching { videoCodec?.stop() }
        runCatching { videoCodec?.release() }
        videoCodec = null
        runCatching { audioCodec?.stop() }
        runCatching { audioCodec?.release() }
        audioCodec = null
    }

    companion object {
        private const val CODEC_TIMEOUT_US = 10_000L
        private const val EOS_TIMEOUT_US = 50_000L
        private const val FRAME_DURATION_US = 1_000_000L / LiveFormat.FRAMES_PER_SECOND
        private const val KEYFRAME_INTERVAL_US = ((LiveFormat.SEGMENT_SECONDS - 0.5 / LiveFormat.FRAMES_PER_SECOND) * 1_000_000.0).toLong()
        private const val MIN_SEGMENT_US = 1_000_000L
        private const val AUDIO_LAG_TOLERANCE_US = 500_000L
        private const val AUDIO_DRIFT_TOLERANCE_SAMPLES = (LiveFormat.AUDIO_SAMPLE_RATE * 0.04).toLong()
        private const val AUDIO_MAX_INPUT_BYTES = 16_384

        private fun copyOutputBytes(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo): ByteArray {
            if (info.size <= 0) return ByteArray(0)
            val buffer = codec.getOutputBuffer(index) ?: return ByteArray(0)
            buffer.position(info.offset)
            buffer.limit(info.offset + info.size)
            val bytes = ByteArray(info.size)
            buffer.get(bytes)
            return bytes
        }

        private fun ByteBuffer.toByteArray(): ByteArray {
            val dup = duplicate()
            val out = ByteArray(dup.remaining())
            dup.get(out)
            return out
        }

        private fun sameVideoConfig(a: Fmp4Muxer.VideoConfig, b: Fmp4Muxer.VideoConfig): Boolean =
            a.width == b.width &&
                a.height == b.height &&
                a.sps.size == b.sps.size &&
                a.pps.size == b.pps.size &&
                a.sps.zip(b.sps).all { (x, y) -> x.contentEquals(y) } &&
                a.pps.zip(b.pps).all { (x, y) -> x.contentEquals(y) }

        /** Converts captured PCM of any channel count and sample rate to 48 kHz interleaved stereo 16-bit PCM. */
        internal fun toStereo48k(frame: LiveAudioFrame): ShortArray {
            val channels = frame.channelCount.coerceAtLeast(1)
            val inFrames = frame.pcm16.size / channels
            if (inFrames <= 0) return ShortArray(0)
            val stereo = if (channels == 2 && frame.sampleRate == LiveFormat.AUDIO_SAMPLE_RATE) {
                return frame.pcm16
            } else {
                ShortArray(inFrames * 2).also { dst ->
                    for (i in 0 until inFrames) {
                        val base = i * channels
                        val left = frame.pcm16[base]
                        val right = if (channels > 1) frame.pcm16[base + 1] else left
                        dst[i * 2] = left
                        dst[i * 2 + 1] = right
                    }
                }
            }
            if (frame.sampleRate == LiveFormat.AUDIO_SAMPLE_RATE) return stereo
            val outFrames = ((inFrames.toDouble() * LiveFormat.AUDIO_SAMPLE_RATE) / frame.sampleRate.toDouble())
                .roundToLong()
                .toInt()
                .coerceAtLeast(1)
            val resampled = ShortArray(outFrames * 2)
            val ratio = (inFrames - 1).toDouble() / maxOf(1, outFrames - 1).toDouble()
            for (i in 0 until outFrames) {
                val srcPos = i * ratio
                val idx0 = srcPos.toInt().coerceIn(0, inFrames - 1)
                val idx1 = (idx0 + 1).coerceIn(0, inFrames - 1)
                val frac = srcPos - idx0
                for (ch in 0 until 2) {
                    val s0 = stereo[idx0 * 2 + ch].toDouble()
                    val s1 = stereo[idx1 * 2 + ch].toDouble()
                    resampled[i * 2 + ch] = (s0 + (s1 - s0) * frac).roundToLong().toInt().coerceIn(-32768, 32767).toShort()
                }
            }
            return resampled
        }

        /** Writes rotated + letterboxed YUV_420_888 into a MediaCodec input [Image]. */
        private fun writeFittedYuvToImage(frame: LiveVideoFrame, image: Image, dstW: Int, dstH: Int) {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            writeFittedYuv(
                frame = frame,
                dstW = dstW,
                dstH = dstH,
                putY = { x, y, value -> yPlane.buffer.put(y * yPlane.rowStride + x * yPlane.pixelStride, value) },
                putUv = { cx, cy, uVal, vVal ->
                    uPlane.buffer.put(cy * uPlane.rowStride + cx * uPlane.pixelStride, uVal)
                    vPlane.buffer.put(cy * vPlane.rowStride + cx * vPlane.pixelStride, vVal)
                }
            )
        }

        /** Fallback writer when `getInputImage` is unavailable: writes tightly packed NV12. */
        private fun writeFittedYuvToNv12(frame: LiveVideoFrame, buffer: ByteBuffer, dstW: Int, dstH: Int): Int {
            buffer.clear()
            val uvOffset = dstW * dstH
            writeFittedYuv(
                frame = frame,
                dstW = dstW,
                dstH = dstH,
                putY = { x, y, value -> buffer.put(y * dstW + x, value) },
                putUv = { cx, cy, uVal, vVal ->
                    val idx = uvOffset + cy * dstW + cx * 2
                    buffer.put(idx, uVal)
                    buffer.put(idx + 1, vVal)
                }
            )
            return dstW * dstH * 3 / 2
        }

        private data class LetterboxRect(
            val rot: Int,
            val rotW: Int,
            val rotH: Int,
            val fitW: Int,
            val fitH: Int,
            val padX: Int,
            val padY: Int
        )

        private fun computeLetterbox(frame: LiveVideoFrame, dstW: Int, dstH: Int): LetterboxRect {
            val rot = ((frame.rotationDegrees % 360) + 360) % 360
            val rotW = if (rot == 90 || rot == 270) frame.height else frame.width
            val rotH = if (rot == 90 || rot == 270) frame.width else frame.height
            val scale = minOf(dstW.toDouble() / rotW.toDouble(), dstH.toDouble() / rotH.toDouble())
            val fitW = ((rotW * scale).toInt() and 1.inv()).coerceIn(2, dstW)
            val fitH = ((rotH * scale).toInt() and 1.inv()).coerceIn(2, dstH)
            val padX = ((dstW - fitW) / 2) and 1.inv()
            val padY = ((dstH - fitH) / 2) and 1.inv()
            return LetterboxRect(rot, rotW, rotH, fitW, fitH, padX, padY)
        }

        private inline fun writeFittedYuv(
            frame: LiveVideoFrame,
            dstW: Int,
            dstH: Int,
            putY: (Int, Int, Byte) -> Unit,
            putUv: (Int, Int, Byte, Byte) -> Unit
        ) {
            val rect = computeLetterbox(frame, dstW, dstH)
            writeFittedLuma(frame, dstW, dstH, rect, putY)
            writeFittedChroma(frame, dstW / 2, dstH / 2, rect, putUv)
        }

        private inline fun writeFittedLuma(
            frame: LiveVideoFrame,
            dstW: Int,
            dstH: Int,
            rect: LetterboxRect,
            putY: (Int, Int, Byte) -> Unit
        ) {
            val yBlack: Byte = 16
            for (dy in 0 until dstH) {
                val inY = dy in rect.padY until (rect.padY + rect.fitH)
                val ry = if (inY) ((dy - rect.padY) * rect.rotH) / rect.fitH else 0
                for (dx in 0 until dstW) {
                    val value = if (!inY || dx !in rect.padX until (rect.padX + rect.fitW)) {
                        yBlack
                    } else {
                        val rx = ((dx - rect.padX) * rect.rotW) / rect.fitW
                        val (sx, sy) = unrotate(rx, ry, frame.width, frame.height, rect.rot)
                        frame.y[sy * frame.yRowStride + sx]
                    }
                    putY(dx, dy, value)
                }
            }
        }

        private inline fun writeFittedChroma(
            frame: LiveVideoFrame,
            halfDstW: Int,
            halfDstH: Int,
            rect: LetterboxRect,
            putUv: (Int, Int, Byte, Byte) -> Unit
        ) {
            val uvNeutral: Byte = 128.toByte()
            val padX = rect.padX / 2
            val padY = rect.padY / 2
            val fitW = rect.fitW / 2
            val fitH = rect.fitH / 2
            for (cy in 0 until halfDstH) {
                val inY = cy in padY until (padY + fitH)
                val ry = if (inY) ((cy - padY) * (rect.rotH / 2)) / fitH else 0
                for (cx in 0 until halfDstW) {
                    if (!inY || cx !in padX until (padX + fitW)) {
                        putUv(cx, cy, uvNeutral, uvNeutral)
                    } else {
                        val rx = ((cx - padX) * (rect.rotW / 2)) / fitW
                        val (sx, sy) = unrotate(rx, ry, frame.width / 2, frame.height / 2, rect.rot)
                        val uvIdx = sy * frame.uvRowStride + sx * frame.uvPixelStride
                        putUv(cx, cy, frame.u[uvIdx], frame.v[uvIdx])
                    }
                }
            }
        }

        private fun unrotate(rx: Int, ry: Int, srcW: Int, srcH: Int, rot: Int): Pair<Int, Int> = when (rot) {
            90 -> ry.coerceIn(0, srcW - 1) to (srcH - 1 - rx).coerceIn(0, srcH - 1)
            180 -> (srcW - 1 - rx).coerceIn(0, srcW - 1) to (srcH - 1 - ry).coerceIn(0, srcH - 1)
            270 -> (srcW - 1 - ry).coerceIn(0, srcW - 1) to rx.coerceIn(0, srcH - 1)
            else -> rx.coerceIn(0, srcW - 1) to ry.coerceIn(0, srcH - 1)
        }
    }
}
