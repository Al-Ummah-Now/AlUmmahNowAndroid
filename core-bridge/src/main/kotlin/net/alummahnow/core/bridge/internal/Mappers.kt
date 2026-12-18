package net.alummahnow.core.bridge.internal

import net.alummahnow.core.bridge.model.Chapter
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.SubtitleTrack
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary

internal fun VideoDto.toSummary() = VideoSummary(
    id = id,
    title = LocalizedText(title, titleLocalized),
    thumbnailUrl = thumbnailUrl,
    durationSeconds = duration?.toLong()?.takeIf { it > 0 },
    views = views,
    channelId = channelId,
    channelName = channelName,
    // The website's publishedDateOf: the publish date once recorded, else the upload date.
    publishedAt = publishedAt?.takeIf { it.isNotBlank() } ?: dateCreated,
    localizedChannelName = channelName?.let { LocalizedText(it, channelNameLocalized) }
        ?: channelNameLocalized.takeIf { it.isNotEmpty() }?.let { LocalizedText("", it) },
    category = category,
    channelAvatarUrl = channelAvatarUrl?.takeIf { it.isNotBlank() },
    channelVerified = channelIsVerified == true
)

internal fun VideoDto.toDetail() = VideoDetail(
    summary = toSummary(),
    description = LocalizedText(description, descriptionLocalized),
    playUrl = playUrl,
    availableResolutions = availableResolutions,
    chapters = chapters?.chapters.orEmpty()
        .sortedBy { it.startTime }
        .map { Chapter(it.id, it.startTime, it.endTime, LocalizedText(it.title, it.titleLocalized)) },
    subtitles = subtitles
        .filter { it.status == null || it.status == "ready" }
        .map { SubtitleTrack(it.language, it.label.ifBlank { it.language }, it.url, it.isDefault) },
    likes = likesCount,
    sharesCount = sharesCount,
    ownerUserId = userId?.takeIf { it.isNotBlank() },
    commentsCount = commentsCount,
    tags = tags,
    isLive = isLive,
    isPrivate = isPublic == false && isUnlisted != true,
    isShort = isShort == true,
    // Older records have no uploadStatus; treat them as ready when they carry a play URL.
    isReady = (uploadStatus == null || uploadStatus == "ready") && !playUrl.isNullOrBlank()
)
