package net.alummahnow.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.design.format.aunString
import net.alummahnow.design.format.avatarInitial
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.account.R as AccountR

/**
 * The header's account control, as on the web and in Studio: a "Sign in" pill for a guest, the account's avatar
 * (no ring) once signed in. Hidden when this build has no sign-in.
 */
@Composable
internal fun ViewerAccountControl(
    state: AuthState,
    signInAvailable: Boolean,
    signingIn: Boolean,
    onSignIn: () -> Unit,
    onOpenAccount: () -> Unit
) {
    when (state) {
        is AuthState.SignedIn -> {
            val label = stringResource(R.string.account_menu_cd)
            val description = aunString(R.string.account_menu_named_cd, label, isolate(state.displayName))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = label, onClick = onOpenAccount)
                    .semantics { contentDescription = description }
                    .testTag("account-button"),
                contentAlignment = Alignment.Center
            ) { AccountAvatar(state.displayName, state.avatarUrl, 36.dp) }
        }
        AuthState.SignedOut -> if (signInAvailable) {
            Row(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    .clickable(enabled = !signingIn, role = Role.Button, onClick = onSignIn)
                    .padding(horizontal = FanousTokens.Spacing.md)
                    .testTag("signin-button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.xs)
            ) {
                if (signingIn) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
                }
                Text(
                    stringResource(if (signingIn) R.string.account_signing_in else R.string.account_sign_in),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )
            }
        }
    }
}

internal data class ViewerAccountDestination(
    val title: String,
    val icon: ImageVector,
    val tag: String,
    val onOpen: () -> Unit
)

/** The account sheet: who is signed in, Edit profile, Privacy & data, Sign out, Delete account (Studio's deletion flow). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ViewerAccountSheet(
    account: AuthState.SignedIn,
    deletionStarted: Boolean,
    onSignInAgain: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDismiss: () -> Unit,
    onEditProfile: (() -> Unit)? = null,
    onPrivacy: (() -> Unit)? = null,
    destinations: List<ViewerAccountDestination> = emptyList(),
    identities: @Composable () -> Unit = {}
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("account-sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        ViewerAccountSheetContent(
            account,
            deletionStarted,
            onSignInAgain,
            onSignOut,
            onDeleteAccount,
            onEditProfile,
            onPrivacy,
            destinations,
            identities
        )
    }
}

@Composable
internal fun ViewerAccountSheetContent(
    account: AuthState.SignedIn,
    deletionStarted: Boolean,
    onSignInAgain: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onEditProfile: (() -> Unit)? = null,
    onPrivacy: (() -> Unit)? = null,
    destinations: List<ViewerAccountDestination> = emptyList(),
    identities: @Composable () -> Unit = {}
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = FanousTokens.Spacing.lg)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
        ) {
            AccountAvatar(account.displayName, account.avatarUrl, 56.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    account.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                val subtitle = when {
                    deletionStarted -> stringResource(AccountR.string.studio_delete_open_account)
                    account.needsReauth -> stringResource(R.string.account_reauth)
                    else -> null
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        HorizontalDivider()
        identities()
        if (account.needsReauth) {
            SheetAction(Icons.AutoMirrored.Filled.Login, stringResource(R.string.account_reauth), "account-reauth", onClick = onSignInAgain)
        }
        onEditProfile?.let {
            SheetAction(Icons.Filled.Edit, stringResource(R.string.account_edit_profile), "account-edit-profile", onClick = it)
        }
        onPrivacy?.let { SheetAction(Icons.Filled.PrivacyTip, stringResource(R.string.account_privacy), "account-privacy", onClick = it) }
        destinations.forEach { destination ->
            SheetAction(destination.icon, destination.title, destination.tag, onClick = destination.onOpen)
        }
        SheetAction(Icons.AutoMirrored.Filled.Logout, stringResource(R.string.account_sign_out), "account-sign-out", onClick = onSignOut)
        HorizontalDivider(Modifier.padding(vertical = FanousTokens.Spacing.xs))
        SheetAction(
            Icons.Filled.DeleteForever,
            stringResource(if (deletionStarted) AccountR.string.studio_delete_finish else AccountR.string.studio_delete_account),
            "account-delete",
            color = MaterialTheme.colorScheme.error,
            onClick = onDeleteAccount
        )
    }
}

/**
 * The "Acting as" layer (as the web's account menu): you first, with your picture, name and a "Personal" tag, then each
 * managed channel with its logo, name and a "Channel" tag. This is the only place an identity is chosen; comment boxes,
 * the post composer, subscribe and playlists only show the acting identity's avatar.
 */
@Composable
internal fun IdentityRows(
    personal: AuthState.SignedIn,
    channels: List<StudioChannel>,
    selected: String?,
    language: String,
    choose: (String?) -> Unit
) {
    val label = stringResource(R.string.account_act_as)
    Column(Modifier.fillMaxWidth().selectableGroup().testTag("account-acting-as")) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = FanousTokens.Spacing.lg)
                .padding(top = FanousTokens.Spacing.sm)
                .semantics { heading() }
        )
        val personalTag = stringResource(R.string.account_identity_personal)
        IdentityRow(personal.displayName, personal.avatarUrl, personalTag, selected == null, "identity-personal") { choose(null) }
        val channelTag = stringResource(R.string.account_identity_channel)
        channels.forEach { channel ->
            IdentityRow(channel.viewerName(language), channel.avatarUrl, channelTag, selected == channel.id, "identity-${channel.id}") {
                choose(channel.id)
            }
        }
    }
}

@Composable
private fun IdentityRow(name: String, photo: String?, tag: String, selected: Boolean, testTag: String, choose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, role = Role.RadioButton, onClick = choose)
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
            .testTag(testTag),
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AccountAvatar(name, photo, 36.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        RadioButton(selected = selected, onClick = null)
    }
}

@Composable
private fun SheetAction(icon: ImageVector, title: String, tag: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = FanousTokens.Spacing.lg, vertical = FanousTokens.Spacing.sm)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.md)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (color == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else color,
            modifier = Modifier.size(24.dp)
        )
        Text(title, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

/** The profile picture, or the name's initial on the tertiary colour (as the web's avatar fallback). */
@Composable
internal fun AccountAvatar(name: String, avatarUrl: String?, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.tertiary),
        contentAlignment = Alignment.Center
    ) {
        val url = avatarUrl?.takeIf { it.startsWith("https://") }
        if (url != null) {
            var shown by remember(url) { mutableStateOf(false) }
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { shown = true },
                modifier = Modifier.size(size).then(if (shown) Modifier.testTag("account-avatar-photo") else Modifier)
            )
        } else {
            Text(
                avatarInitial(name).ifEmpty { "?" },
                color = MaterialTheme.colorScheme.onTertiary,
                modifier = Modifier.testTag("account-avatar-initial")
            )
        }
    }
}
