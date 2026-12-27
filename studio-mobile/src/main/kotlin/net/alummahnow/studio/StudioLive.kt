package net.alummahnow.studio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioLiveStream
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousHeaderBar
import net.alummahnow.design.components.FanousHeaderButton
import net.alummahnow.design.components.FanousHeaderTitle
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.studio.R as StudioR
import net.alummahnow.feature.studio.create.CreateActions
import net.alummahnow.feature.studio.create.CreateScreen
import net.alummahnow.feature.studio.create.LiveStreamsViewModel
import net.alummahnow.feature.studio.live.GoLiveRoute
import net.alummahnow.feature.studio.live.LiveEncoderRoute
import net.alummahnow.feature.studio.live.LiveEncoderViewModel
import net.alummahnow.feature.studio.live.LiveOwner
import net.alummahnow.feature.studio.live.LiveProblem
import net.alummahnow.feature.studio.live.LiveSession
import net.alummahnow.feature.studio.live.LiveSessionState
import net.alummahnow.feature.studio.live.LiveStep

/** What the Create tab shows. */
internal enum class CreatePage { HOME, UPLOAD }

/** A live page over the whole Studio. */
internal enum class LivePage { DEVICE, ENCODER }

/** The Create tab's first page, with the channel's live streams read again on every visit. */
@Composable
internal fun StudioCreateTab(repository: StudioLiveRepository, channelId: String, storeOwner: ViewModelStoreOwner, actions: CreateActions) {
    val streams: LiveStreamsViewModel = viewModel(viewModelStoreOwner = storeOwner, key = "live-streams-$channelId") {
        LiveStreamsViewModel(repository, channelId)
    }
    LifecycleResumeEffect(streams) {
        streams.load()
        onPauseOrDispose { }
    }
    val state by streams.state.collectAsStateWithLifecycle()
    CreateScreen(
        state,
        CreateActions(
            onUpload = actions.onUpload,
            onGoLive = actions.onGoLive,
            onEncoder = actions.onEncoder,
            onRetryStreams = streams::load,
            onGoLiveWith = actions.onGoLiveWith,
            onOpenEncoder = actions.onOpenEncoder,
            onOpenLive = actions.onOpenLive,
            choosing = actions.choosing,
            onChoosing = actions.onChoosing,
            onWatch = actions.onWatch
        )
    )
}

/**
 * The page of the stream from this device. The Terms come before a new stream, as before an upload; a stream that is
 * on already keeps its page whatever the Terms say.
 */
@Composable
internal fun StudioGoLivePage(
    session: LiveSession,
    state: LiveSessionState,
    terms: LiveTerms,
    onClose: () -> Unit,
    onChannel: (LiveOwner) -> Unit
) {
    // Outside the gate, so agreeing does not ask about the same refusal again
    LaunchedEffect(state.problem) { if (state.problem == LiveProblem.TERMS) terms.onRefused() }
    if (state.step == LiveStep.SETUP && !terms.areAccepted) {
        TermsPage(terms) {
            session.close()
            onClose()
        }
    } else {
        GoLiveRoute(session, onLeave = onClose, onChannel = onChannel)
    }
}

/** The stream a notification is about, for someone who manages live streams here; null when it has no page in the app. */
internal suspend fun linkedLiveStream(
    features: StudioRepository,
    streams: StudioLiveRepository?,
    channelId: String,
    streamId: String?
): StudioLiveStream? = try {
    // The list has live streams only: a premiere is made and changed on the website.
    streams?.takeIf { features.features(channelId).live }?.liveStreams(channelId)?.firstOrNull { it.id == streamId }
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    null
}

/** The page of a stream from an encoder. */
@Composable
internal fun StudioEncoderPage(viewModel: LiveEncoderViewModel, terms: LiveTerms, onClose: () -> Unit, onChannel: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.problem) { if (state.problem == LiveProblem.TERMS) terms.onRefused() }
    if (terms.areAccepted) {
        LiveEncoderRoute(viewModel, onClose = onClose, onChannel = onChannel)
    } else {
        TermsPage(terms, onClose)
    }
}

/** [gate] shows what the Creator Terms still ask for. */
internal class LiveTerms(val areAccepted: Boolean, val onRefused: () -> Unit, val gate: @Composable () -> Unit)

@Composable
private fun TermsPage(terms: LiveTerms, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("live-terms")
    ) {
        FanousHeaderBar {
            FanousHeaderButton(
                onClick = onClose,
                contentDescription = stringResource(StudioR.string.studio_live_close),
                icon = Icons.Filled.Close,
                outlined = false,
                modifier = Modifier.testTag("live-terms-close")
            )
            FanousHeaderTitle(stringResource(StudioR.string.studio_create_live), Modifier.weight(1f), large = true)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { terms.gate() }
    }
}

/** Over every Studio page while a stream is on and its page is not: the way back to it. */
@Composable
internal fun StudioLiveBanner(state: LiveSessionState, onReturn: () -> Unit) {
    val f = LocalFanous.current
    val needsCreator = state.step == LiveStep.STOPPED || state.step == LiveStep.LEFT_OVER
    Row(
        Modifier.fillMaxWidth().background(
            f.colors.surfaceRaised.color
        ).padding(horizontal = 16.dp, vertical = 8.dp).testTag("live-banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            stringResource(if (needsCreator) StudioR.string.studio_live_banner_attention else StudioR.string.studio_live_banner),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            color = (if (needsCreator) f.colors.errorText else f.colors.textPrimary).color,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold
        )
        FanousButton(stringResource(StudioR.string.studio_live_banner_return), onReturn, Modifier.testTag("live-banner-return"))
    }
}
