package net.alummahnow.feature.studio.live

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import net.alummahnow.design.format.joinMeta
import net.alummahnow.feature.studio.R

/** The words for [LiveProblem]. They say what to do, and never why the site cannot do more. */
@StringRes
internal fun LiveProblem.text(): Int = when (this) {
    LiveProblem.CAMERA_DENIED -> R.string.studio_live_problem_camera_denied
    LiveProblem.MICROPHONE_DENIED -> R.string.studio_live_problem_microphone_denied
    LiveProblem.NO_CAMERA -> R.string.studio_live_problem_no_camera
    LiveProblem.NO_MICROPHONE -> R.string.studio_live_problem_no_microphone
    LiveProblem.CAMERA_FAILED -> R.string.studio_live_problem_camera_failed
    LiveProblem.NOT_FROM_THIS_DEVICE -> R.string.studio_live_problem_not_from_device
    LiveProblem.KEY_REFUSED -> R.string.studio_live_problem_key_refused
    LiveProblem.REJECTED -> R.string.studio_live_problem_rejected
    LiveProblem.ENCODER -> R.string.studio_live_problem_encoder
    LiveProblem.APP_NOT_OPEN -> R.string.studio_live_problem_app_not_open
    LiveProblem.END_NOT_CONFIRMED -> R.string.studio_live_problem_end_not_confirmed
    LiveProblem.NETWORK -> R.string.studio_live_problem_network
    LiveProblem.SIGNED_OUT -> R.string.studio_error_signed_out
    LiveProblem.TERMS -> R.string.studio_live_problem_terms
    LiveProblem.ALREADY_LIVE -> R.string.studio_live_problem_already_live
    LiveProblem.NOT_NOW -> R.string.studio_live_problem_not_now
    LiveProblem.BUSY -> R.string.studio_live_problem_busy
    LiveProblem.PROVIDER -> R.string.studio_live_problem_provider
    LiveProblem.CHANNEL_MOVING -> R.string.studio_live_problem_channel_moving
    LiveProblem.CHANNEL_SUSPENDED -> R.string.studio_live_problem_channel_suspended
    LiveProblem.REMOVED -> R.string.studio_live_problem_removed
    LiveProblem.FORBIDDEN -> R.string.studio_live_problem_forbidden
    LiveProblem.TITLE_TOO_LONG -> R.string.studio_live_problem_title_too_long
    LiveProblem.TAGS_LEFT -> net.alummahnow.feature.tags.R.string.tags_left
    LiveProblem.CHAT_TOO_LONG -> R.string.studio_live_problem_chat_too_long
    LiveProblem.CHAT_BLOCKED_WORD -> R.string.studio_live_problem_chat_blocked_word
    LiveProblem.CHAT_SLOW -> R.string.studio_live_problem_chat_slow
    LiveProblem.CHAT_REPEATED -> R.string.studio_live_problem_chat_repeated
    LiveProblem.OTHER -> R.string.studio_live_problem_other
}

@StringRes
private fun LiveDeviceKind.label(isTablet: Boolean): Int = when (this) {
    LiveDeviceKind.BACK_CAMERA -> R.string.studio_live_device_back
    LiveDeviceKind.FRONT_CAMERA -> R.string.studio_live_device_front
    LiveDeviceKind.BUILT_IN_MICROPHONE -> if (isTablet) R.string.studio_live_device_builtin else R.string.studio_live_device_phone
    LiveDeviceKind.HEADSET -> R.string.studio_live_device_headset
    LiveDeviceKind.BLUETOOTH -> R.string.studio_live_device_bluetooth
    LiveDeviceKind.USB -> R.string.studio_live_device_usb
    LiveDeviceKind.OTHER -> R.string.studio_live_device_other
}

/** A device in the app's language. The maker's name is added only when two of [all] would read the same. */
@Composable
internal fun liveDeviceName(device: LiveDevice, all: List<LiveDevice> = emptyList()): String {
    val kind = stringResource(device.kind.label(LocalConfiguration.current.smallestScreenWidthDp >= TABLET_WIDTH_DP))
    val isAlone = all.count { it.kind == device.kind } <= 1
    return if (isAlone || device.name == null) kind else joinMeta(kind, device.name)
}

private const val TABLET_WIDTH_DP = 600
