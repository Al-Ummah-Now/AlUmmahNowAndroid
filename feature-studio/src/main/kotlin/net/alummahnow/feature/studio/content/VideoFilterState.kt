package net.alummahnow.feature.studio.content

import net.alummahnow.core.bridge.studio.ContentTypeFilter
import net.alummahnow.core.bridge.studio.DurationFilter
import net.alummahnow.core.bridge.studio.UploadedFilter
import net.alummahnow.core.bridge.studio.VideoFilters
import net.alummahnow.core.bridge.studio.VisibilityFilter

/**
 * The Videos list's filters, one system as the web's Studio (AlUmmahNow `apps/web/src/lib/studio/filter-state.ts`,
 * `docs/studio/VIDEO-FILTERS.md`): every filter is added from one Filter menu (phone: one Filters sheet) and, while set,
 * shows as a chip with × to remove it, with one Clear all. A filter at its default is not set. Sort and the status are
 * not filters: Clear all leaves them, and they are not counted.
 */
enum class VideoFilterKey {
    VISIBILITY,
    TYPE,
    DURATION,
    UPLOADED,
    CATEGORY,
    LANGUAGE,
    HAS_TITLE_SUGGESTION,
    HAS_DUPLICATES;

    /** A yes/no filter: one toggle, no list of values. */
    val toggle: Boolean get() = this == HAS_TITLE_SUGGESTION || this == HAS_DUPLICATES
}

/** Whether [key] holds a value other than its default. */
fun VideoFilters.isSet(key: VideoFilterKey): Boolean = when (key) {
    VideoFilterKey.VISIBILITY -> visibility != VisibilityFilter.ALL
    VideoFilterKey.TYPE -> type != ContentTypeFilter.ALL
    VideoFilterKey.DURATION -> duration != DurationFilter.ALL
    VideoFilterKey.UPLOADED -> uploaded != UploadedFilter.ALL
    VideoFilterKey.CATEGORY -> category.isNotEmpty()
    VideoFilterKey.LANGUAGE -> language.isNotEmpty()
    VideoFilterKey.HAS_TITLE_SUGGESTION -> hasTitleSuggestion
    VideoFilterKey.HAS_DUPLICATES -> hasDuplicates
}

/** [key] back at its default (its chip's ×). */
fun VideoFilters.cleared(key: VideoFilterKey): VideoFilters = when (key) {
    VideoFilterKey.VISIBILITY -> copy(visibility = VisibilityFilter.ALL)
    VideoFilterKey.TYPE -> copy(type = ContentTypeFilter.ALL)
    VideoFilterKey.DURATION -> copy(duration = DurationFilter.ALL)
    VideoFilterKey.UPLOADED -> copy(uploaded = UploadedFilter.ALL)
    VideoFilterKey.CATEGORY -> copy(category = "")
    VideoFilterKey.LANGUAGE -> copy(language = "")
    VideoFilterKey.HAS_TITLE_SUGGESTION -> copy(hasTitleSuggestion = false)
    VideoFilterKey.HAS_DUPLICATES -> copy(hasDuplicates = false)
}

/** [key] set to [value], an option's [FilterOption.value] (a toggle takes "true" or ""). */
fun VideoFilters.with(key: VideoFilterKey, value: String): VideoFilters = when (key) {
    VideoFilterKey.VISIBILITY -> copy(visibility = VisibilityFilter.entries.firstOrNull { it.apiValue == value } ?: VisibilityFilter.ALL)
    VideoFilterKey.TYPE -> copy(type = ContentTypeFilter.entries.firstOrNull { it.apiValue == value } ?: ContentTypeFilter.ALL)
    VideoFilterKey.DURATION -> copy(duration = DurationFilter.entries.firstOrNull { it.apiValue == value } ?: DurationFilter.ALL)
    VideoFilterKey.UPLOADED -> copy(uploaded = UploadedFilter.entries.firstOrNull { it.apiValue == value } ?: UploadedFilter.ALL)
    VideoFilterKey.CATEGORY -> copy(category = value)
    VideoFilterKey.LANGUAGE -> copy(language = value)
    VideoFilterKey.HAS_TITLE_SUGGESTION -> copy(hasTitleSuggestion = value == TRUE)
    VideoFilterKey.HAS_DUPLICATES -> copy(hasDuplicates = value == TRUE)
}

/** The value [key] holds now, as an option's [FilterOption.value]. */
fun VideoFilters.valueOf(key: VideoFilterKey): String = when (key) {
    VideoFilterKey.VISIBILITY -> visibility.apiValue
    VideoFilterKey.TYPE -> type.apiValue
    VideoFilterKey.DURATION -> duration.apiValue
    VideoFilterKey.UPLOADED -> uploaded.apiValue
    VideoFilterKey.CATEGORY -> category
    VideoFilterKey.LANGUAGE -> language
    VideoFilterKey.HAS_TITLE_SUGGESTION -> if (hasTitleSuggestion) TRUE else ""
    VideoFilterKey.HAS_DUPLICATES -> if (hasDuplicates) TRUE else ""
}

/** The filters that are set among [offered], in menu order: one removable chip each. */
fun VideoFilters.active(offered: Collection<VideoFilterKey>): List<VideoFilterKey> = VideoFilterKey.entries.filter {
    it in offered &&
        isSet(it)
}

/** Every filter off; only those that are [offered] are kept from being sent, so nothing hidden stays set. */
fun VideoFilters.onlyOffered(offered: Collection<VideoFilterKey>): VideoFilters =
    VideoFilterKey.entries.filterNot { it in offered }.fold(this) { f, key -> f.cleared(key) }

internal const val TRUE = "true"
