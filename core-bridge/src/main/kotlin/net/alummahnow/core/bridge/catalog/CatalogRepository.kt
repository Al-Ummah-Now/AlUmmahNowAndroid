package net.alummahnow.core.bridge.catalog

import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoFeedPage
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.studio.UserFeatures

/**
 * Public catalogue reads. Backed by `aun-api` in the Rust core once the UniFFI AAR ships; until then by
 * [TemporaryCatalogRepository] (OkHttp against the public API).
 */
interface CatalogRepository {
    /** Home rails in display order. Empty rails are dropped. */
    suspend fun homeRails(): List<Rail>

    suspend fun rankedHomeRails(language: String): List<Rail> = homeRails()

    suspend fun publicChannel(id: String, byHandle: Boolean = false): PublicChannel = throw
        net.alummahnow.core.bridge.CoreError.NotFound("channel")

    suspend fun publicChannelContent(channelId: String, tab: String, cursor: String?): PublicChannelPage =
        PublicChannelPage(emptyList())

    suspend fun publicPlaylist(id: String): PublicPlaylist = throw net.alummahnow.core.bridge.CoreError.NotFound("playlist")

    suspend fun publicShorts(after: String?): VideoFeedPage = VideoFeedPage(emptyList())

    suspend fun newestVideos(cursor: String?): VideoFeedPage = VideoFeedPage(emptyList())

    suspend fun video(id: String): VideoDetail

    /**
     * Audio-first stream for Listen mode and Android Auto (`GET /api/v1/videos/:id/audio`, signed-in only).
     * A [AudioStream.Refused] answer (401, `403 kids_mode_restricted`, `404 feature_off`, ...) must stop
     * playback: callers never fall back to the video stream. Network failures throw.
     */
    suspend fun audioStream(videoId: String, bearerToken: String?): AudioStream =
        AudioStream.Refused(status = 404, code = "feature_off")

    /**
     * The caller's feature switches (`GET /api/me/features`). Returns null when the request failed
     * (offline, 5xx), so callers keep their last-known answer instead of treating a failure as "off".
     */
    suspend fun viewerFeatures(bearerToken: String?): UserFeatures? = UserFeatures.NONE

    /** Videos to show next to [video] (same category first, then trending), excluding [video] itself. */
    suspend fun related(video: VideoDetail, limit: Int = 12): List<VideoSummary>

    suspend fun discoverySearch(query: DiscoveryQuery, cursor: String? = null): DiscoveryPage =
        DiscoveryPage(emptyList())

    suspend fun discoveryExplore(language: String?): DiscoveryExplore = DiscoveryExplore()

    suspend fun exploreTrending(language: String?): ExploreTrending = ExploreTrending(emptyList(), null)

    suspend fun discoveryCategories(): List<DiscoveryCategory> = emptyList()

    suspend fun discoveryChannelSuggestions(query: String): List<DiscoverySuggestion> = emptyList()

    suspend fun discoverySuggestions(query: String): List<DiscoverySuggestion> = emptyList()

    suspend fun search(query: String, limit: Int = 20): List<VideoSummary>
}
