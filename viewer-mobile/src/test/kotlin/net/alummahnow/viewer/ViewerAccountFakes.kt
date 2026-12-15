package net.alummahnow.viewer

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.auth.SessionAuthBridge
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.design.format.currentLocale
import net.alummahnow.fixtures.BrandChannel

/** An [AccountSession] in memory: what Studio's `CoreAccountSession` does, without aun-auth or a browser. */
internal class FakeAccountSession : AccountSession {
    override val accounts = MutableStateFlow<List<StudioAccount>>(emptyList())
    override val active = MutableStateFlow<StudioAccount?>(null)
    val signedOut = mutableListOf<String>()
    val completed = mutableListOf<String>()

    /** Who the next redirect signs in. */
    var next: StudioAccount = SALMA

    fun sign(account: StudioAccount) {
        accounts.value = accounts.value.filter { it.userId != account.userId } + account
        active.value = account
    }

    override fun beginSignIn(mode: SignInMode): String = AUTHORIZE_URL

    override suspend fun completeSignIn(redirectUrl: String): StudioAccount {
        completed += redirectUrl
        if ("error=" in redirectUrl) throw CoreError.Unavailable("denied")
        sign(next)
        return next
    }

    override fun switchTo(userId: String) {
        active.value = accounts.value.first { it.userId == userId }
    }

    override fun setActiveChannel(channelId: String?) = Unit

    override suspend fun signOut(userId: String): String {
        signedOut += userId
        accounts.value = accounts.value.filter { it.userId != userId }
        if (active.value?.userId == userId) active.value = accounts.value.firstOrNull()
        return LOGOUT_URL
    }

    override val logoutUrl: String = LOGOUT_URL

    override suspend fun removeLocally(userId: String) {
        accounts.value = accounts.value.filter { it.userId != userId }
        if (active.value?.userId == userId) active.value = null
    }

    override suspend fun accessToken(): String? = active.value?.let { "token-${it.userId}" }

    companion object {
        const val AUTHORIZE_URL = "https://auth.qa.alummahnow.net/authorize?client_id=viewer&state=s1"
        const val LOGOUT_URL = "https://auth.qa.alummahnow.net/logout"
        const val REDIRECT = "alummahnow://auth/callback?code=c1&state=s1"
        val SALMA = StudioAccount("u-salma", "Salma Haddad", "salma@example.com", null, null, needsReauth = false)
        val OMAR = StudioAccount("u-omar", "Omar Saleh", "omar@example.com", null, null, needsReauth = false)
    }
}

/** The brand channel's videos on Home; no live streams. */
internal class BrandCatalog(private val arabic: Boolean = false) : CatalogRepository {
    private val recent = BrandChannel.published.map { BrandChannel.summary(it, arabic) }
    override suspend fun homeRails() = listOf(
        Rail(RailKind.RECENT, recent),
        Rail(RailKind.POPULAR, recent.sortedByDescending { it.views })
    )
    override suspend fun video(id: String): VideoDetail = throw CoreError.NotFound(id)
    override suspend fun related(video: VideoDetail, limit: Int) = emptyList<VideoSummary>()
    override suspend fun search(query: String, limit: Int) = emptyList<VideoSummary>()
}

internal class NoLive : LiveRepository {
    override suspend fun features() = LiveFeatures(chat = false, premieres = false, events = false)
    override suspend fun streams(status: LiveStatus, event: LiveEventType?) = emptyList<LiveStream>()
    override suspend fun stream(id: String): LiveStream = throw CoreError.NotFound(id)
    override suspend fun state(id: String) = LiveState(LiveStatus.ENDED, playbackUrl = null, chatEnabled = false)
    override suspend fun chat(id: String) = LiveChatPage(emptyList())
    override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
    override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null
}

/** A viewer container with sign-in: [session] behind the same [SessionAuthBridge] the app uses. */
internal class SignInContainer(context: Context, override val session: FakeAccountSession, arabic: Boolean = false) : ViewerContainer {
    private val bridge = SessionAuthBridge(session, CoroutineScope(Dispatchers.Unconfined))
    override val catalog: CatalogRepository = BrandCatalog(arabic)
    override val live: LiveRepository = NoLive()
    override val displayPrefs = DisplayPrefsStore(context)
    override val blockStore = ViewerBlockStore()
    override val authState: StateFlow<AuthState> = bridge.state
    val forgotten = mutableListOf<String>()

    override suspend fun signOut() = bridge.signOut()
    override fun forget(userId: String) {
        forgotten += userId
    }
}

/** Fixture title cards ("fixture:thumbs/<name>.jpg", from :feature-home's test resources) drawn without network. */
@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun WithFixtureImages(content: @Composable () -> Unit) {
    val language = currentLocale().language
    val handler = remember(language) {
        AsyncImagePreviewHandler { request ->
            val path = (request.data as? String)?.removePrefix("fixture:")
            val file = if (language == "ar") path else path?.removeSuffix(".jpg") + ".en.jpg"
            val bitmap = file?.let { FixtureImages::class.java.getResourceAsStream("/$it") }?.use { BitmapFactory.decodeStream(it) }
            requireNotNull(bitmap) { "No fixture image for ${request.data}" }.asImage()
        }
    }
    CompositionLocalProvider(LocalInspectionMode provides true, LocalAsyncImagePreviewHandler provides handler, content = content)
}

private object FixtureImages
