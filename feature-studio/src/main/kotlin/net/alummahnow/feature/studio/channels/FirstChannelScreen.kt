package net.alummahnow.feature.studio.channels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.alummahnow.core.bridge.SupportLinks
import net.alummahnow.core.bridge.studio.UpgradeMode
import net.alummahnow.design.components.ErrorState
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.components.FanousMaterialKind
import net.alummahnow.design.components.FullScreenLoading
import net.alummahnow.design.components.fanousMaterial
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.currentLocale
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.studio.studioText
import net.alummahnow.feature.studio.terms.CreatorTermsError
import net.alummahnow.feature.studio.terms.CreatorTermsGate
import net.alummahnow.feature.studio.terms.CreatorTermsLoading
import net.alummahnow.feature.studio.terms.CreatorTermsUiState
import net.alummahnow.feature.studio.terms.CreatorTermsViewModel

/** The page of an account without a channel, with the Terms where the channel needs them first. */
@Composable
fun FirstChannelRoute(
    model: FirstChannelViewModel,
    terms: CreatorTermsViewModel,
    onOpenUrl: (String) -> Unit,
    onCreateProfile: () -> Unit,
    webHost: String,
    modifier: Modifier = Modifier,
    /** Channels that invited this person; 0 hides the way to them. */
    invitations: Int = 0,
    onInvitations: () -> Unit = {}
) {
    val state by model.state.collectAsStateWithLifecycle()
    val termsState by terms.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.resumed() }
    val asking = ((state as? FirstChannelUiState.Page)?.step as? FirstChannelStep.Form)?.askingTerms == true
    if (!asking) {
        FirstChannelScreen(
            state,
            FirstChannelActions(
                onName = model::rename,
                onCreate = model::create,
                onRefresh = model::refresh,
                onRetry = model::load,
                onReviewTerms = model::reviewTerms,
                onCreateProfile = onCreateProfile,
                onOpenUrl = onOpenUrl,
                invitations = invitations,
                onInvitations = onInvitations
            ),
            webHost,
            modifier
        )
        return
    }
    BackHandler(onBack = model::leaveTerms)
    val accepted = termsState == CreatorTermsUiState.Accepted
    LaunchedEffect(accepted) { if (accepted) model.termsAccepted() }
    when (val t = termsState) {
        CreatorTermsUiState.Loading, CreatorTermsUiState.Accepted -> CreatorTermsLoading(modifier)
        CreatorTermsUiState.Failed -> CreatorTermsError(onRetry = terms::load, modifier = modifier)
        is CreatorTermsUiState.Required -> CreatorTermsGate(
            saving = t.saving,
            error = t.errorRes?.let { stringResource(it) },
            onOpenUrl = onOpenUrl,
            onAgree = terms::accept,
            webHost = webHost,
            modifier = modifier,
            agreement = t.agreement,
            title = stringResource(R.string.studio_first_terms_title),
            body = stringResource(R.string.studio_first_terms_body)
        )
    }
}

class FirstChannelActions(
    val onName: (String) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onReviewTerms: () -> Unit = {},
    val onCreateProfile: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val invitations: Int = 0,
    val onInvitations: () -> Unit = {}
)

@Composable
fun FirstChannelScreen(state: FirstChannelUiState, actions: FirstChannelActions, webHost: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().fanousMaterial(FanousMaterialKind.Page, RectangleShape)) {
        when (state) {
            FirstChannelUiState.Loading -> FullScreenLoading()
            is FirstChannelUiState.Failed -> ErrorState(studioText(state.message), actions.onRetry)
            is FirstChannelUiState.Page -> Page(state, actions, webHost)
        }
    }
}

@Composable
private fun Page(state: FirstChannelUiState.Page, actions: FirstChannelActions, webHost: String) {
    Box(
        Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(FanousTokens.Spacing.lg)
            .testTag("first-channel"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .fanousMaterial(FanousMaterialKind.Card, RoundedCornerShape(FanousTokens.Radius.xl))
                .padding(FanousTokens.Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            when (val step = state.step) {
                is FirstChannelStep.Form -> {
                    Heading(stringResource(R.string.studio_first_title), stringResource(R.string.studio_first_body))
                    NameForm(step, actions)
                    ChannelUses(showUpload = step.canUpload)
                }
                is FirstChannelStep.NotAllowed -> {
                    NotAllowed(step, actions, webHost)
                    ChannelUses(showUpload = true)
                }
                FirstChannelStep.Suspended -> {
                    Heading(stringResource(R.string.studio_first_suspended_title), stringResource(R.string.studio_first_suspended_body))
                    ContactButton(actions, webHost)
                }
                FirstChannelStep.PendingDeletion -> {
                    Heading(stringResource(R.string.studio_first_deletion_title), stringResource(R.string.studio_first_deletion_body))
                    ContactButton(actions, webHost)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (actions.invitations > 0) {
                WideButton(
                    aunString(R.string.studio_team_invitations_count, actions.invitations),
                    "first-channel-invitations",
                    actions.onInvitations,
                    kind = FanousButtonKind.Secondary,
                    icon = Icons.Filled.MailOutline
                )
            }
            RefreshRow(state, actions.onRefresh)
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() }
    )
    BodyText(body)
}

@Composable
private fun BodyText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NameForm(form: FirstChannelStep.Form, actions: FirstChannelActions) {
    // With the keyboard up, the button stays in view with the field.
    val both = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(focused, keyboard, form.error) { if (focused) both.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(both), verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        OutlinedTextField(
            value = form.name,
            onValueChange = actions.onName,
            label = { Text(stringResource(R.string.studio_first_name)) },
            enabled = !form.creating,
            isError = form.error?.fix == FirstChannelError.Fix.NAME,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (form.canCreate) actions.onCreate() }),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.testTag("first-channel-name")
        )
        form.error?.let { error ->
            Text(
                studioText(error.message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("first-channel-error").semantics { liveRegion = LiveRegionMode.Assertive }
            )
            when (error.fix) {
                FirstChannelError.Fix.PROFILE ->
                    WideButton(stringResource(R.string.studio_first_create_profile), "first-channel-profile", actions.onCreateProfile)
                FirstChannelError.Fix.TERMS ->
                    WideButton(stringResource(R.string.studio_first_review_terms), "first-channel-terms", actions.onReviewTerms)
                else -> Unit
            }
        }
        WideButton(
            stringResource(if (form.creating) R.string.studio_first_creating else R.string.studio_first_create),
            "first-channel-create",
            actions.onCreate,
            kind = FanousButtonKind.Primary,
            enabled = form.canCreate
        )
    }
}

@Composable
private fun ColumnScope.NotAllowed(step: FirstChannelStep.NotAllowed, actions: FirstChannelActions, webHost: String) {
    val language = currentLocale().language
    // Paid tiers are neither offered nor mentioned: a Play app may not send people to buy them elsewhere.
    val requests = step.upgrade == UpgradeMode.REQUEST
    Heading(
        stringResource(if (step.another) R.string.studio_first_no_more_title else R.string.studio_first_not_yet_title),
        stringResource(if (requests) R.string.studio_first_request_body else R.string.studio_first_no_more_body)
    )
    if (requests) {
        BrowserButton(stringResource(R.string.studio_first_request), "first-channel-upgrade", FanousButtonKind.Primary) {
            actions.onOpenUrl(SupportLinks.upgradeUrl(language, webHost))
        }
    } else {
        ContactButton(actions, webHost)
    }
    BodyText(stringResource(R.string.studio_first_member))
}

@Composable
private fun ContactButton(actions: FirstChannelActions, webHost: String) {
    val language = currentLocale().language
    BrowserButton(stringResource(R.string.studio_contact), "first-channel-contact", FanousButtonKind.Secondary) {
        actions.onOpenUrl(SupportLinks.contactUrl(language, webHost))
    }
}

/** A button that leaves the app: the icon shows it, and the spoken label says it. */
@Composable
private fun BrowserButton(text: String, tag: String, kind: FanousButtonKind, onClick: () -> Unit) {
    val spoken = aunString(R.string.studio_first_opens_browser, text)
    WideButton(
        text,
        tag,
        onClick,
        kind = kind,
        icon = Icons.AutoMirrored.Filled.OpenInNew,
        modifier = Modifier.semantics { contentDescription = spoken }
    )
}

@Composable
private fun WideButton(
    text: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: FanousButtonKind = FanousButtonKind.Secondary,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    FanousButton(
        text = text,
        onClick = onClick,
        kind = kind,
        icon = icon,
        enabled = enabled,
        wrap = true,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)
    )
}

/** What a channel is for in this app: only what the app has. */
@Composable
private fun ChannelUses(showUpload: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm), modifier = Modifier.testTag("first-channel-uses")) {
        Text(
            stringResource(R.string.studio_first_uses),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = FanousTokens.Spacing.sm).semantics { heading() }
        )
        if (showUpload) Use(Icons.Filled.CloudUpload, stringResource(R.string.studio_first_use_upload))
        Use(Icons.Filled.Edit, stringResource(R.string.studio_first_use_edit))
        Use(Icons.Filled.Insights, stringResource(R.string.studio_first_use_views))
    }
}

@Composable
private fun Use(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        BodyText(text)
    }
}

@Composable
private fun RefreshRow(state: FirstChannelUiState.Page, onRefresh: () -> Unit) {
    val working = state.refresh == FirstChannelRefresh.Working
    val busy = working || (state.step as? FirstChannelStep.Form)?.creating == true
    WideButton(
        stringResource(if (working) R.string.studio_first_refreshing else R.string.studio_first_refresh),
        "first-channel-refresh",
        onRefresh,
        kind = FanousButtonKind.Ghost,
        icon = Icons.Filled.Refresh,
        enabled = !busy
    )
    val note = when (val refresh = state.refresh) {
        FirstChannelRefresh.NothingNew -> R.string.studio_first_nothing_new
        is FirstChannelRefresh.Failed -> refresh.message
        else -> null
    }
    if (note != null) {
        Text(
            studioText(note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("first-channel-refresh-note").semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}
