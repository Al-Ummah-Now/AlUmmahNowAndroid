package net.alummahnow.feature.studio.live

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.AunLog

/**
 * The Go live page of [session]. The page only shows and asks: the stream belongs to the app, so this may come and go.
 * Camera and microphone are asked for here, on the first visit, and notifications with Go live.
 *
 * [onLeave] takes the page away; what is on air stays on air. [onChannel] opens the channel after the stream.
 */
@Composable
fun GoLiveRoute(session: LiveSession, onLeave: () -> Unit, onChannel: (LiveOwner) -> Unit) {
    val state by session.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val permissions = rememberLivePermissions(session, activity)
    var isEndAsked by rememberSaveable { mutableStateOf(false) }
    var isChatToggled by rememberSaveable { mutableStateOf(false) }
    val previewView = remember(context) {
        PreviewView(context).apply {
            // A texture, not a surface of its own: it is clipped to the card, and its last picture can be kept
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    AttachToScreen(session, previewView, activity)
    KeepScreenOn(isOn = state.step == LiveStep.STARTING || state.step == LiveStep.ON_AIR)
    LaunchedEffect(state.step) {
        if (state.step == LiveStep.SETUP) permissions.askOnce()
        if (state.step != LiveStep.ON_AIR) isEndAsked = false
    }

    val leave = {
        session.close()
        onLeave()
    }
    if (state.step == LiveStep.ENDED) {
        BackHandler(onBack = leave)
        LiveEndedScreen(state.endedPage(), onChannel = {
            val owner = state.owner
            leave()
            if (owner != null) onChannel(owner)
        }, onDone = leave)
        return
    }
    BackHandler { if (state.step == LiveStep.STARTING) session.cancelStart() else leave() }
    val actions = GoLiveActions(
        onClose = leave,
        onSwitchCamera = session::switchCamera,
        onMicrophone = session::selectMicrophone,
        onMicrophonesOpened = session::refreshDevices,
        onDraft = session::updateDraft,
        onGoLive = { permissions.goLive() },
        onCancelStart = session::cancelStart,
        onAllow = permissions::allow,
        onRetryCamera = session::pageShown,
        onMute = session::toggleMute,
        onLight = session::toggleTorch,
        onToggleChat = { isChatToggled = !isChatToggled },
        onChatText = session::setChatText,
        onSendChat = session::sendChat,
        onAskEnd = { isEndAsked = true },
        onStayLive = { isEndAsked = false },
        onEnd = {
            isEndAsked = false
            session.keepPicture(previewView.bitmap?.asImageBitmap())
            session.end()
        }
    )
    val page = GoLivePage(
        isAskingPermission = permissions.isAsking,
        mustUseSettings = permissions.mustUseSettings,
        areNotificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled(),
        isEndAsked = isEndAsked,
        isChatToggled = isChatToggled
    )
    GoLiveScreen(state, page, actions) { modifier ->
        // One view for the page's life: the camera keeps its surface when the layout around it changes
        AndroidView(
            factory = {
                (previewView.parent as? ViewGroup)?.removeView(previewView)
                previewView
            },
            modifier = modifier
        )
    }
}

internal fun LiveSessionState.endedPage() = LiveEndedState(
    title = draft.title,
    lengthSeconds = elapsedSeconds(endedAtMs ?: 0),
    endedHere = endedHere,
    hasRecording = hasRecording,
    picture = lastPicture,
    thumbnailUrl = thumbnailUrl,
    peakViewers = peakViewers,
    chatMessages = chatCount?.takeIf { draft.allowChat }?.toLong()
)

/** Tells [session] when the page is on the screen. A rotation is not leaving it: the camera stays open meanwhile. */
@Composable
private fun AttachToScreen(session: LiveSession, view: PreviewView, activity: Activity?) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(session, view, owner) {
        fun shown() {
            session.setPreview(view.surfaceProvider)
            session.pageShown()
        }
        fun hidden() {
            if (activity?.isChangingConfigurations != true) session.pageHidden()
        }
        // An observer added late is told the events so far, ON_START among them
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                shown()
            } else if (event == Lifecycle.Event.ON_STOP) {
                hidden()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            session.setPreview(null)
            hidden()
        }
    }
}

@Composable
private fun KeepScreenOn(isOn: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, isOn) {
        view.keepScreenOn = isOn
        onDispose { view.keepScreenOn = false }
    }
}

private class LivePermissions(
    private val session: LiveSession,
    private val context: Context,
    private val isAskingState: MutableState<Boolean>,
    private val wasAskedState: MutableState<Boolean>,
    private val mustUseSettingsState: MutableState<Boolean>
) {
    val isAsking: Boolean get() = isAskingState.value
    val mustUseSettings: Boolean get() = mustUseSettingsState.value

    /** Set by the launchers, which need this object first. */
    var askCamera: () -> Unit = {}
    var askNotifications: () -> Unit = {}
    var isGoLiveWaiting = false

    fun askOnce() {
        if (wasAskedState.value || missingLivePermission(context) == null) return
        ask()
    }

    fun ask() {
        wasAskedState.value = true
        isAskingState.value = true
        askCamera()
    }

    /** Only the permission: allowing the camera never starts a stream by itself. */
    fun allow() {
        isGoLiveWaiting = false
        if (!mustUseSettings) {
            ask()
            return
        }
        try {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
        } catch (_: ActivityNotFoundException) {
            AunLog.w("studio.live", "no app settings on this device")
        }
    }

    /** Whatever is still missing is asked first. Without camera or microphone nothing starts; notifications may be refused. */
    fun goLive() {
        when {
            missingLivePermission(context) != null -> if (mustUseSettings) {
                allow()
            } else {
                isGoLiveWaiting = true
                ask()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !NotificationManagerCompat.from(context).areNotificationsEnabled() -> askNotifications()
            else -> session.goLive()
        }
    }

    fun answered(canAskAgain: Boolean) {
        isAskingState.value = false
        val isMissing = missingLivePermission(context) != null
        mustUseSettingsState.value = isMissing && !canAskAgain
        session.pageShown()
        val goOn = isGoLiveWaiting && !isMissing
        isGoLiveWaiting = false
        if (goOn) goLive()
    }
}

@Composable
private fun rememberLivePermissions(session: LiveSession, activity: Activity?): LivePermissions {
    val context = LocalContext.current
    val isAsking = remember { mutableStateOf(false) }
    val wasAsked = rememberSaveable { mutableStateOf(false) }
    val mustUseSettings = rememberSaveable { mutableStateOf(false) }
    val permissions = remember(session, context) { LivePermissions(session, context, isAsking, wasAsked, mustUseSettings) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer ->
        val refused = answer.filterValues { !it }.keys
        permissions.answered(
            canAskAgain =
            refused.isNotEmpty() && refused.all { activity?.shouldShowRequestPermissionRationale(it) == true }
        )
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { session.goLive() }
    permissions.askCamera = { camera.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    permissions.askNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    return permissions
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
