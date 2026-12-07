package net.alummahnow.core.bridge.catalog

/** Answer of `GET /api/v1/videos/:id/audio` (E14-D5: existing HLS assets only, never persisted). */
sealed interface AudioStream {
    /** [url] is a short-lived (possibly signed) HLS URL: play it, never store it. */
    data class Available(val url: String, val trackId: String?) : AudioStream

    /** The server said no (signed out, Kids Mode, feature off, not found, not ready). Playback must stop. */
    data class Refused(val status: Int, val code: String?) : AudioStream
}

/** Thrown when the server refuses the audio stream; the player shows an error instead of playing video. */
class AudioStreamRefusedException(val refusal: AudioStream.Refused) :
    IllegalStateException("audio_refused: ${refusal.status} ${refusal.code.orEmpty()}")
