package net.alummahnow.feature.studio.live

/**
 * One captured video frame in YUV_420_888 layout. Copied out of CameraX's [androidx.camera.core.ImageProxy]
 * immediately so camera buffers are never held across threads.
 */
class LiveVideoFrame(
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val timestampNs: Long,
    val y: ByteArray,
    val u: ByteArray,
    val v: ByteArray,
    val yRowStride: Int,
    val uvRowStride: Int,
    val uvPixelStride: Int
)

/** One chunk of captured 16-bit signed little-endian PCM audio. */
class LiveAudioFrame(
    val pcm16: ShortArray,
    val sampleRate: Int,
    val channelCount: Int,
    val timestampNs: Long
)

/** Why picture and sound stopped for now. The stream stays on air and goes on by itself. */
enum class LiveInterruption {
    /** A phone call or another app holds the camera or microphone. */
    IN_USE_ELSEWHERE,

    /** The camera was lost or stopped temporarily by the system (heat, multi-window, recoverable error). */
    CAMERA_UNAVAILABLE
}

/** Permanent failure from the capture system. */
sealed interface LiveSourceFailure {
    data object CameraDenied : LiveSourceFailure
    data object MicrophoneDenied : LiveSourceFailure
    data object NoCamera : LiveSourceFailure
    data object NoMicrophone : LiveSourceFailure

    /** The capture system refused to start or failed fatally; carries a short reason code. */
    data class System(val code: Int) : LiveSourceFailure
}

class LiveSourceException(val failure: LiveSourceFailure) : Exception("live source failure: $failure")

sealed interface LiveSourceEvent {
    data class Video(val frame: LiveVideoFrame) : LiveSourceEvent
    data class Audio(val frame: LiveAudioFrame) : LiveSourceEvent
    data class Interrupted(val reason: LiveInterruption) : LiveSourceEvent
    data object Resumed : LiveSourceEvent
    data class Failed(val failure: LiveSourceFailure) : LiveSourceEvent
}

/** What a camera or microphone is. The page names it in the app's language. */
enum class LiveDeviceKind { BACK_CAMERA, FRONT_CAMERA, BUILT_IN_MICROPHONE, HEADSET, BLUETOOTH, USB, OTHER }

data class LiveDevice(
    val id: String,
    /** The maker's own name for it, when it has one. */
    val name: String?,
    val kind: LiveDeviceKind = LiveDeviceKind.OTHER
)

/**
 * Where the picture and sound come from: the device's camera and microphone ([CameraXFrameSource]),
 * or a synthetic source in tests.
 */
interface LiveFrameSource {
    /** Starts capture and delivers events in order until [stop]. Throws [LiveSourceException] on setup failure. */
    suspend fun start(onEvent: (LiveSourceEvent) -> Unit)

    suspend fun stop()

    /** Fixes the stream's orientation from how the device is held now. True when upright (720x1280). */
    suspend fun lockOrientation(): Boolean

    suspend fun cameras(): List<LiveDevice>

    suspend fun microphones(): List<LiveDevice>

    suspend fun currentCamera(): LiveDevice?

    suspend fun currentMicrophone(): LiveDevice?

    suspend fun selectCamera(id: String)

    suspend fun selectMicrophone(id: String)

    suspend fun hasTorch(): Boolean = false

    suspend fun setTorchEnabled(enabled: Boolean): Boolean = false
}
