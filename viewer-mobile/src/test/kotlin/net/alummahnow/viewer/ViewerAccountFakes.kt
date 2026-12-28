package net.alummahnow.viewer

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.auth.AuthState
import net.alummahnow.core.bridge.auth.SessionAuthBridge
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.live.LiveChatMessage
import net.alummahnow.core.bridge.live.LiveChatPage
import net.alummahnow.core.bridge.live.LiveEventType
import net.alummahnow.core.bridge.live.LiveFeatures
import net.alummahnow.core.bridge.live.LiveRepository
import net.alummahnow.core.bridge.live.LiveState
import net.alummahnow.core.bridge.live.LiveStatus
import net.alummahnow.core.bridge.live.LiveStream
import net.alummahnow.core.bridge.model.LocalizedText
import net.alummahnow.core.bridge.model.Rail
import net.alummahnow.core.bridge.model.RailKind
import net.alummahnow.core.bridge.model.VideoDetail
import net.alummahnow.core.bridge.model.VideoSummary
import net.alummahnow.core.bridge.safety.ViewerBlockStore
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.SignInMode
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.viewer.CommentAuthor
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.feature.viewer.terms.ViewerTermsStore
import net.alummahnow.fixtures.BrandChannel
import net.alummahnow.fixtures.FakeViewerRepository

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

    override fun setActiveChannel(channelId: String?) {
        active.value?.let { sign(it.copy(activeChannelId = channelId)) }
    }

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
    override suspend fun video(id: String): VideoDetail {
        val v = BrandChannel.published.firstOrNull { it.id == id } ?: throw CoreError.NotFound(id)
        return VideoDetail(
            summary = BrandChannel.summary(v, arabic),
            description = LocalizedText("A recitation of the whole surah.", mapOf("ar" to "تلاوة السورة كاملة.")),
            playUrl = null,
            availableResolutions = emptyList(),
            chapters = emptyList(),
            subtitles = emptyList(),
            likes = 312,
            // The shared fake thread holds four comments: the pill and the comments card agree.
            commentsCount = 4,
            tags = emptyList(),
            isLive = false,
            isReady = true
        )
    }
    override suspend fun related(video: VideoDetail, limit: Int) = recent.filter { it.id != video.id }.take(limit)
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

/** One live stream from the brand channel with its chat running. */
internal class ChatLive(private val arabic: Boolean = false) : LiveRepository {
    val stream = LiveStream(
        id = STREAM,
        title = if (arabic) "بث مباشر: ليلة الجمعة" else "Live: Friday night",
        status = LiveStatus.LIVE,
        channelId = BrandChannel.CHANNEL_ID,
        channelName = BrandChannel.name(arabic),
        viewers = 214
    )
    var messages = listOf(
        LiveChatMessage(
            "m1",
            if (arabic) "يوسف" else "Yusuf",
            if (arabic) "السلام عليكم جميعًا" else "Salam everyone",
            60_000,
            userId = "u-yusuf"
        ),
        LiveChatMessage(
            "m2",
            if (arabic) "مريم" else "Maryam",
            if (arabic) "الصوت واضح، جزاكم الله خيرًا" else "The sound is clear, thank you",
            90_000,
            userId = "u-maryam"
        ),
        LiveChatMessage(
            "m3",
            BrandChannel.name(arabic),
            if (arabic) "أهلًا بكم، نبدأ بعد دقيقة" else "Welcome, we start in a minute",
            120_000,
            LiveChatMessage.Role.OWNER,
            "u-brand"
        )
    )
    override suspend fun features() = LiveFeatures(chat = true, premieres = false, events = false)
    override suspend fun streams(status: LiveStatus, event: LiveEventType?) = if (status == LiveStatus.LIVE) listOf(stream) else emptyList()
    override suspend fun stream(id: String): LiveStream = stream
    override suspend fun state(
        id: String
    ) = LiveState(LiveStatus.LIVE, playbackUrl = "https://x.test/live.m3u8", chatEnabled = true, viewers = 214)
    override suspend fun chat(id: String) = LiveChatPage(messages)
    override suspend fun chatReplay(id: String, fromMs: Long, toMs: Long) = LiveChatPage(emptyList())
    override suspend fun beat(id: String, viewerId: String, leaving: Boolean): Long? = null

    companion object {
        const val STREAM = "live-1"
    }
}

/** A viewer container with sign-in: [session] behind the same [SessionAuthBridge] the app uses. */
internal class SignInContainer(
    context: Context,
    override val session: FakeAccountSession,
    arabic: Boolean = false,
    override val viewer: FakeViewerRepository? = FakeViewerRepository(arabic),
    private val channels: List<StudioChannel> = emptyList(),
    override val live: LiveRepository = NoLive()
) : ViewerContainer {
    override fun viewerFor(userId: String?, channelId: String?): FakeViewerRepository? {
        val channel = channels.firstOrNull { it.id == channelId }
        viewer?.commentAuthor = CommentAuthor(
            userId,
            channelId,
            channel?.name ?: viewer.profileState.displayName,
            if (channel == null) viewer.profileState.avatarUrl else channel.avatarUrl,
            null
        )
        return viewer
    }

    override suspend fun accessibleChannels() = channels
    private val bridge = SessionAuthBridge(session, CoroutineScope(Dispatchers.Unconfined))
    private val brand = BrandCatalog(arabic)

    /** The account that owns every video; null keeps the fixture's. */
    var ownerUserId: String? = null
    override val catalog: CatalogRepository = object : CatalogRepository by brand {
        override suspend fun video(id: String) = brand.video(id).let { it.copy(ownerUserId = ownerUserId ?: it.ownerUserId) }
    }
    override val displayPrefs = DisplayPrefsStore(context)
    override val blockStore = ViewerBlockStore()
    override val viewerTerms = ViewerTermsStore()
    override val authState: StateFlow<AuthState> = bridge.state
    val forgotten = mutableListOf<String>()

    override suspend fun signOut() = bridge.signOut()
    override fun forget(userId: String) {
        forgotten += userId
    }
}
