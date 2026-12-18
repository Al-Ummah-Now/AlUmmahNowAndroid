package net.alummahnow.viewer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.viewer.LocalText
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.core.bridge.viewer.ViewerProfile
import net.alummahnow.core.bridge.viewer.ViewerRepository
import net.alummahnow.feature.viewer.privacy.PrivacyActions
import net.alummahnow.feature.viewer.privacy.PrivacyScreen
import net.alummahnow.feature.viewer.privacy.PrivacyViewModel
import net.alummahnow.feature.viewer.profile.CropScreen
import net.alummahnow.feature.viewer.profile.EditLanguage
import net.alummahnow.feature.viewer.profile.ProfileActions
import net.alummahnow.feature.viewer.profile.ProfileScreen
import net.alummahnow.feature.viewer.profile.ProfileViewModel
import net.alummahnow.feature.viewer.profile.decodePicked

/** The sign-in account's own settings page (`profile.` beside the issuer: `profile.auth.alummahnow.net`). */
internal fun accountSettingsUrl(issuer: String = BuildConfig.AUTH_ISSUER): String =
    "https://profile." + (Uri.parse(issuer).host ?: "auth.alummahnow.net") + "/"

/** [state] with the name and photo of the profile saved in the app, until the session's own catch up. */
internal fun withProfileFace(state: AuthState, face: ViewerProfile?, language: String): AuthState {
    val signedIn = state as? AuthState.SignedIn ?: return state
    fun local(text: LocalText?, fallback: String?): String? =
        (if (language == "ar") text?.ar else text?.en)?.takeIf { it.isNotBlank() } ?: fallback
    val first = local(face?.firstNameText, face?.firstName)
    val last = local(face?.lastNameText, face?.lastName)
    val name = listOf(local(face?.displayNameText, face?.displayName), listOfNotNull(first, last).joinToString(" "), signedIn.displayName)
        .firstOrNull { !it.isNullOrBlank() && '@' !in it && it != face?.handle }.orEmpty()
    return signedIn.copy(displayName = name, avatarUrl = if (face == null) signedIn.avatarUrl else face.avatarUrl)
}

/** The website's Privacy & data page. */
internal fun privacySiteUrl(language: String) = "${BuildConfig.WEB_BASE_URL}/${if (language == "ar") "ar" else "en"}/settings/privacy"

/**
 * The website's profile editor in the app. A picked picture is cropped on the device (the web's sizes), then uploaded;
 * [onSaved] gets each saved profile so the header shows the new name and photo.
 */
@Composable
internal fun ProfileRoute(
    repository: ViewerRepository,
    userId: String,
    locale: Locale,
    onBack: () -> Unit,
    openPage: (String) -> Unit,
    onSaved: (ViewerProfile) -> Unit,
    onSignIn: () -> Unit
) {
    val vm: ProfileViewModel = viewModel(key = "profile-$userId") {
        ProfileViewModel(repository, ZoneId.systemDefault().id, if (locale.language == "ar") EditLanguage.AR else EditLanguage.EN)
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    LaunchedEffect(vm) { vm.savedProfile.collect(onSaved) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<ProfileImage?>(null) }
    var crop by remember { mutableStateOf<Pair<ProfileImage, ImageBitmap>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val kind = picking
        picking = null
        if (uri == null || kind == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { decodePicked(context.contentResolver, uri) }
            if (bitmap == null) vm.imageUnreadable() else crop = kind to bitmap.asImageBitmap()
        }
    }
    val cropping = crop
    if (cropping != null) {
        CropScreen(
            source = cropping.second,
            kind = cropping.first,
            onDone = { bytes ->
                crop = null
                vm.upload(cropping.first, bytes)
            },
            onCancel = { crop = null }
        )
        return
    }
    ProfileScreen(
        state = state,
        actions = ProfileActions(
            onBack = onBack,
            onLanguage = vm::setLanguage,
            onEdit = vm::edit,
            onTimezone = vm::setTimezone,
            onSave = vm::save,
            onPick = { kind ->
                picking = kind
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onRemove = vm::remove,
            onRetry = vm::load,
            onAccountSettings = { openPage(accountSettingsUrl()) }
        )
    )
    askSignIn()
}

/** Settings → Privacy & data: the usage-data switch, download and delete the account's data, the sign-in account. */
@Composable
internal fun PrivacyRoute(
    repository: ViewerRepository,
    userId: String,
    locale: Locale,
    usageData: Boolean,
    onUsageData: ((Boolean) -> Unit)?,
    onBack: () -> Unit,
    openPage: (String) -> Unit,
    onDeleteAccount: () -> Unit,
    onSignIn: () -> Unit
) {
    val vm: PrivacyViewModel = viewModel(key = "privacy-$userId") { PrivacyViewModel(repository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val askSignIn = rememberNotices(vm.notices, onSignIn)
    val context = LocalContext.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) {
            vm.exportCancelled()
        } else {
            vm.saveExport { json ->
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("no output")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
            }
        }
    }
    LaunchedEffect(vm) { vm.saveAs.collect { name -> saver.launch(name) } }
    PrivacyScreen(
        state = state,
        usageData = usageData,
        actions = PrivacyActions(
            onBack = onBack,
            onUsageData = onUsageData,
            onExport = vm::export,
            onErase = vm::erase,
            onAccountSettings = { openPage(accountSettingsUrl()) },
            onDeleteAccount = onDeleteAccount,
            onOpenOnSite = { openPage(privacySiteUrl(locale.language)) }
        )
    )
    askSignIn()
}
