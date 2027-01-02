package net.alummahnow.viewer.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.alummahnow.core.bridge.ads.AdCountEvent
import net.alummahnow.core.bridge.ads.AdItem
import net.alummahnow.core.bridge.ads.AdLanguage
import net.alummahnow.core.bridge.ads.AdPick
import net.alummahnow.core.bridge.ads.AdSurface
import net.alummahnow.core.bridge.ads.AdViewer
import net.alummahnow.core.bridge.ads.OwnAds
import net.alummahnow.core.bridge.auth.AuthState

/**
 * The one ad of a page opening: picked once, and the same until the page is left. It is asked for after the page's own
 * content, so its card comes only while its place is out of view: nothing the person is looking at moves. A page drawn
 * within minutes of the last answer has its ad from the start. Without an ad there is no card and no gap.
 *
 * On the video page the place is in view from the start. For a person known to get ads, what stands below it waits up to a
 * second for the answer ([isHolding]) and comes together with the card, or without one. Nobody else waits.
 *
 * It outlives a turned device; [leave] ends the opening when the person goes to another page.
 */
internal class PageAd(private val ads: OwnAds, val surface: AdSurface, private val sending: CoroutineScope) : ViewModel() {
    /** One opening of a page: another video, language or account is another one. */
    data class Opening(val page: String, val language: AdLanguage, val viewer: AdViewer)

    /** Picked, and waiting for its place to be out of view unless it is [shown] already. */
    var waiting by mutableStateOf<AdPick?>(null)
        private set

    /** The ad the card shows. */
    var shown by mutableStateOf<AdItem?>(null)
        private set

    /** The card has been on the screen: it stays, whatever its age. Until then it has to be good at the moment it is drawn. */
    var isDrawn by mutableStateOf(false)
        private set

    /** The card went while the person may be looking: its room stays until it is out of view. */
    var isRoomKept by mutableStateOf(false)
        private set

    /** What stands below the ad's place is not drawn yet. */
    var isHolding by mutableStateOf(false)
        private set

    /** Goes up when the page has to ask again. */
    var round by mutableIntStateOf(0)
        private set

    val language: AdLanguage get() = opening?.language ?: AdLanguage.ENGLISH

    private var opening: Opening? = null
    private var isAllowed = false
    private var shownPick: AdPick? = null
    private var isDone = false
    private var wasAway = false
    private var asking: Job? = null
    private var checking: Deferred<Boolean>? = null
    private val counted = mutableSetOf<AdCountEvent>()

    /**
     * Called while the page is being drawn, so an ad already known is in its place from the first frame. [isFirstDraw]:
     * the page's own content is drawn for the first time, so nothing of it is on the screen that could move.
     */
    fun open(next: Opening, allowed: Boolean, isFirstDraw: Boolean) {
        if (next == opening && allowed == isAllowed) return
        if (next != opening) {
            takeAway(keepRoom = opening != null)
            opening = next
            isDone = false
            counted.clear()
        }
        isAllowed = allowed
        if (!allowed) {
            takeAway(keepRoom = true)
        } else if (shown == null && !isDone) {
            ads.fromMemory(surface, next.language)?.let(::show)
            if (shown == null && isFirstDraw && getsAdsInView()) {
                isRoomKept = false
                isHolding = true
            }
        }
    }

    /** The place is in view as the page opens, and this person is known to get ads. */
    private fun getsAdsInView() = surface == AdSurface.WATCH && ads.isKnownOn

    fun stopHolding() {
        isHolding = false
    }

    /** Beside the video's own loading: whether this person gets ads, so that it is known once the video is there. */
    fun check() {
        if (surface == AdSurface.WATCH) checking = viewModelScope.async { ads.isOn() }
    }

    /** The answer of [check] once, if it was about [viewer]; after that a new one. */
    private suspend fun isOn(viewer: AdViewer): Boolean {
        val checked = checking?.await()
        checking = null
        return if (checked != null && viewer == ads.viewer) checked else ads.isOn()
    }

    /** The page's own content is there. An ad that was known already is checked, a missing one is asked for. */
    fun ask() {
        val asked = opening ?: return
        val isSettled = isDone || waiting != null
        if (!isAllowed || isSettled || asking?.isActive == true) return
        asking = viewModelScope.launch {
            if (shown != null) {
                if (!isOn(asked.viewer) && asked == opening) takeAway(keepRoom = true)
            } else {
                val pick = ads.ask(surface, asked.language, asked.viewer, isOn(asked.viewer))
                if (asked == opening && isAllowed) {
                    isDone = pick == null
                    if (isHolding && pick != null) show(pick) else waiting = pick
                    isHolding = false
                }
            }
        }
    }

    /** The place is out of view: what waited for that happens now. */
    fun onPlaceAway() {
        isRoomKept = false
        val pick = waiting ?: return
        waiting = null
        if (ads.mayShow(pick)) {
            show(pick)
        } else {
            round++
        }
    }

    /** Whether the card may be drawn now: its answer may have grown old, or the ad ended, since it was put in its place. */
    fun mayDraw(): Boolean = isDrawn || shownPick?.let(ads::mayShow) == true

    fun goodForMs(): Long = shownPick?.let(ads::goodForMs) ?: 0

    fun onDrawn() {
        if (mayDraw()) isDrawn = true else onTooOld()
    }

    /** Never on the screen, and no longer good: asked for again. */
    fun onTooOld() {
        if (isDrawn || shown == null) return
        takeAway(keepRoom = false)
        round++
    }

    private fun show(pick: AdPick) {
        shownPick = pick
        isDrawn = false
        shown = pick.ad
        isRoomKept = false
    }

    private fun takeAway(keepRoom: Boolean) {
        asking?.cancel()
        waiting = null
        isHolding = false
        isRoomKept = keepRoom && (shown != null || isRoomKept)
        shown = null
        shownPick = null
    }

    fun hide() {
        val ad = shown ?: return
        ads.hide(ad.id)
        takeAway(keepRoom = false)
        isDone = true
    }

    /** Each event once for this opening, however often the card is drawn. Sent beside whatever happens next. */
    fun count(event: AdCountEvent) {
        val ad = shown ?: return
        val language = language
        if (counted.add(event)) sending.launch { ads.count(ad, surface, language, event) }
    }

    fun onAppLeft() {
        wasAway = true
    }

    /**
     * Back in the app: whether this person gets ads is read again, as they may have become a member on the website. An ad
     * from an answer older than five minutes does not come back with the screen; this is a new opening.
     */
    fun onAppBack() {
        if (!wasAway) return
        wasAway = false
        val pick = shownPick
        if (pick == null) {
            // Not seen yet: asked for again, for who it is now
            waiting = null
        } else if (!ads.isFresh(pick)) {
            takeAway(keepRoom = false)
            counted.clear()
        }
        round++
    }

    fun leave() {
        takeAway(keepRoom = false)
        opening = null
        isAllowed = false
    }
}

/**
 * The ad of the page that calls it, or null in a build without ads. [allowed]: this page may have one. [ready]: its own
 * content is there. [page] is what is open (the video's id). A change of [account] is another opening.
 */
@Composable
internal fun rememberPageAd(
    ads: OwnAds?,
    surface: AdSurface,
    language: AdLanguage,
    account: AuthState,
    sending: CoroutineScope?,
    allowed: Boolean,
    ready: Boolean,
    page: String = ""
): PageAd? {
    if (ads == null || sending == null) return null
    val ad = viewModel(key = "ad-${surface.key}") { PageAd(ads, surface, sending) }
    val opening = PageAd.Opening(page, language, remember(ads, account) { ads.viewer })
    // While drawing, so that an ad already known is in the first frame. The same opening again changes nothing
    // Coming back to a page under another one is not its first draw: its place in the list must hold
    var wasDrawn by rememberSaveable(page) { mutableStateOf(false) }
    ad.open(opening, allowed, isFirstDraw = ready && !wasDrawn)
    LaunchedEffect(page, ready) { if (ready) wasDrawn = true }
    LaunchedEffect(ad, opening) { ad.check() }
    LaunchedEffect(ad, opening, allowed, ready, ad.round) { if (allowed && ready) ad.ask() }
    LaunchedEffect(ad, ad.isHolding) {
        if (ad.isHolding) {
            delay(HOLD_MS)
            ad.stopHolding()
        }
    }
    val activity = LocalContext.current.activity()
    // The app's own coming and going, not the page's: a page under another one has stopped too
    val app = activity as? LifecycleOwner ?: LocalLifecycleOwner.current
    LifecycleEventEffect(Lifecycle.Event.ON_STOP, app) { ad.onAppLeft() }
    LifecycleEventEffect(Lifecycle.Event.ON_START, app) { ad.onAppBack() }
    DisposableEffect(ad) { onDispose { if (activity?.isChangingConfigurations != true) ad.leave() } }
    return ad
}

private const val HOLD_MS = 1000L

/** Draws nothing. Waits until the item [key] of [list] is out of view whenever the ad's place has to change its height. */
@Composable
internal fun KeepPlaceSteady(ad: PageAd, list: LazyListState, key: Any) {
    LaunchedEffect(ad, list, ad.waiting, ad.isRoomKept) {
        if (ad.waiting == null && !ad.isRoomKept) return@LaunchedEffect
        snapshotFlow { list.layoutInfo.visibleItemsInfo.none { it.key == key } }.first { it }
        ad.onPlaceAway()
    }
    LaunchedEffect(ad, list, ad.shown) {
        if (ad.shown == null || ad.isDrawn) return@LaunchedEffect
        val seen = withTimeoutOrNull(ad.goodForMs()) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == key && it.size > 0 } }.first { it }
        }
        if (seen == null) ad.onTooOld() else ad.onDrawn()
    }
}

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** For [OwnAds]: goes on while the device sleeps, and no change of the date moves it. */
internal fun adClock(): Long = SystemClock.elapsedRealtime()
