package net.alummahnow.core.bridge.catalog

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import net.alummahnow.core.bridge.internal.ServerRowsSerializer
import net.alummahnow.core.bridge.model.CreditedChannel
import net.alummahnow.core.bridge.model.VideoCollaborator
import net.alummahnow.core.bridge.model.VideoCredit

data class DiscoveryQuery(
    val text: String,
    val type: String? = null,
    val format: String? = null,
    val duration: String? = null,
    val date: String? = null,
    val language: String? = null,
    val category: String? = null,
    val verified: Boolean = false,
    val channelId: String? = null,
    val sort: String? = null
) {
    val parameters: Map<String, String>
        get() = mapOf(
            "q" to text.trim().take(200).ifEmpty { null },
            "type" to type,
            "format" to format,
            "duration" to duration,
            "date" to date,
            "language" to language,
            "category" to category,
            "verified" to "true".takeIf { verified },
            "channelId" to channelId,
            "sort" to sort
        ).mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

    val canSearch: Boolean get() = parameters.keys.any { it != "sort" }
}

@Serializable
data class DiscoveryPage(@Serializable(ServerRowsSerializer::class) val results: List<DiscoveryHit>, val nextCursor: String? = null)

@Serializable
data class DiscoveryHit(
    val type: String,
    val id: String,
    val video: DiscoveryEntity? = null,
    val channel: DiscoveryEntity? = null,
    val playlist: DiscoveryEntity? = null,
    val post: DiscoveryEntity? = null
) {
    val entity get() = when (type) {
        "video" -> video
        "channel" -> channel
        "playlist" -> playlist
        "post" -> post
        else -> null
    }
}

@Serializable
data class DiscoveryEntity(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val content: String? = null,
    val description: String? = null,
    val descriptionLocalized: Map<String, String> = emptyMap(),
    val coverUrl: String? = null,
    val handle: String? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val nameLocalized: Map<String, String> = emptyMap(),
    val channelId: String? = null,
    val channelName: String? = null,
    val channelNameLocalized: Map<String, String> = emptyMap(),
    val duration: Double? = null,
    val thumbnailUrl: String? = null,
    val avatarUrl: String? = null,
    val isShort: Boolean = false,
    val views: Long? = null,
    val videosCount: Long? = null,
    val subscribersCount: Long? = null,
    val dateCreated: String? = null,
    val publishedAt: String? = null,
    val channelAvatarUrl: String? = null,
    val cover: DiscoveryCover? = null,
    val userId: String? = null,
    /** A post's picture: an address, or an object with one. */
    val image: JsonElement? = null,
    val gifUrl: String? = null,
    val poll: JsonElement? = null,
    val videoId: String? = null,
    val pinned: Boolean = false,
    val createdAt: String? = null,
    /** The other channels credited on a video, in the owner's order. */
    @Serializable(ServerRowsSerializer::class) val collaborators: List<VideoCollaborator> = emptyList()
) {
    fun label(language: String): String =
        titleLocalized[language] ?: nameLocalized[language] ?: title ?: name ?: content?.ifBlank { null }
            ?: text(poll, "question").orEmpty()

    /** What a post shows above its text. */
    val picture: String? get() = text(image, "url") ?: gifUrl?.ifBlank { null }

    /** The channels named on a video, or null for one channel. [channel] is the owner when the row names it apart. */
    fun credit(language: String, channel: DiscoveryEntity? = null): VideoCredit? = VideoCredit.of(
        CreditedChannel(
            channelId ?: channel?.id,
            channelNameLocalized[language] ?: channel?.label(language) ?: channelName.orEmpty(),
            channel?.handle,
            channelAvatarUrl ?: channel?.avatarUrl
        ),
        collaborators,
        language
    )

    private fun text(value: JsonElement?, key: String): String? =
        ((value as? JsonObject)?.get(key) ?: value).let { it as? JsonPrimitive }?.contentOrNull?.ifBlank { null }

    /** The date to show: when it was published, else when it was uploaded. */
    val shownDate: String? get() = publishedAt?.takeIf { it.isNotBlank() } ?: dateCreated ?: createdAt
}

@Serializable
data class DiscoveryCover(val thumbnailUrl: String? = null)

@Serializable
data class DiscoverySuggestion(
    val type: String,
    val text: String,
    val id: String? = null,
    val subtitle: String? = null,
    val titleLocalized: Map<String, String> = emptyMap(),
    val metadata: JsonObject? = null
) {
    val category: String? get() = (metadata?.get("category") as? JsonPrimitive)?.contentOrNull
}

@Serializable
data class DiscoveryCategory(val value: String, val label: Map<String, String>, val retired: Boolean = false, val count: Long = 0)

@Serializable
internal data class DiscoveryCategoryEnvelope(val result: DiscoveryCategoryResult)

@Serializable
internal data class DiscoveryCategoryResult(@Serializable(ServerRowsSerializer::class) val categories: List<DiscoveryCategory>)
