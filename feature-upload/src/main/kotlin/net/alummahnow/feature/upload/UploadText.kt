package net.alummahnow.feature.upload

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import net.alummahnow.core.bridge.model.VideoTitle
import net.alummahnow.core.bridge.studio.SpaceShortfall
import net.alummahnow.design.format.aunPlural
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.fileSizeLabel
import net.alummahnow.design.format.titleTooLongText

/** An upload message with the numbers it shows, formatted with the app's digits (٠–٩ in Arabic). */
@Composable
fun uploadText(@StringRes id: Int): String = when (id) {
    R.string.upload_error_too_many -> aunString(id, UploadViewModel.MAX_FILES)
    R.string.upload_error_schedule_soon -> aunString(id, UploadViewModel.MIN_SCHEDULE_AHEAD.toMinutes())
    UploadViewModel.TITLE_TOO_LONG -> titleTooLongText(VideoTitle.MAX)
    else -> aunString(id)
}

/** The batch doesn't fit on the device: how much its copies need and how much is free, the noun agreeing with the count. */
@Composable
fun noRoomText(noRoom: NoRoom): String = aunPlural(
    R.plurals.upload_no_room,
    noRoom.videos,
    noRoom.videos,
    fileSizeLabel(noRoom.shortfall.neededBytes),
    fileSizeLabel(noRoom.shortfall.freeBytes)
)

/** A queued video that had no room for its copy when its turn came. */
@Composable
fun noRoomRowText(shortfall: SpaceShortfall): String =
    aunString(R.string.upload_no_room_row, fileSizeLabel(shortfall.neededBytes), fileSizeLabel(shortfall.freeBytes))
