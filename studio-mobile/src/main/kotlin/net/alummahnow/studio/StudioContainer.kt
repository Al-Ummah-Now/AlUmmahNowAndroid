package net.alummahnow.studio

import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import net.alummahnow.core.bridge.duplicates.DemoDuplicatesRepository
import net.alummahnow.core.bridge.duplicates.DuplicatesRepository
import net.alummahnow.core.bridge.notifications.NotificationsRepository
import net.alummahnow.core.bridge.notifications.PushRegistration
import net.alummahnow.core.bridge.playlistsuggest.DemoPlaylistSuggestRepository
import net.alummahnow.core.bridge.playlistsuggest.PlaylistSuggestRepository
import net.alummahnow.core.bridge.studio.AccountSession
import net.alummahnow.core.bridge.studio.ChannelTeamRepository
import net.alummahnow.core.bridge.studio.CollaborationsRepository
import net.alummahnow.core.bridge.studio.StudioLiveRepository
import net.alummahnow.core.bridge.studio.StudioRepository
import net.alummahnow.core.bridge.studio.UploadQueue
import net.alummahnow.core.bridge.studio.deletion.AccountDeletion
import net.alummahnow.core.bridge.studio.deletion.DeletionRecords
import net.alummahnow.core.bridge.telemetry.NullTelemetryService
import net.alummahnow.core.bridge.telemetry.TelemetryService
import net.alummahnow.design.theme.DisplayPrefsStore
import net.alummahnow.feature.studio.live.LiveSession

/** What [StudioApp] needs. [AppContainer] is the real one; tests hand in fakes. */
interface StudioContainer {
    val session: AccountSession

    /** Acts as whichever account is active when it is called. */
    val repository: StudioRepository
    val uploads: UploadQueue
    val exports: PendingExports

    /** Acts as [userId] only, whoever is active: for a record that must never land on another account. */
    fun repositoryFor(userId: String): StudioRepository

    /** Duplicate-management client scoped to [userId]. */
    fun duplicatesFor(userId: String): DuplicatesRepository = DemoDuplicatesRepository()

    /** Suggested playlists and suggested videos (AUN-PLAYLIST-SUGGEST) scoped to [userId]. */
    fun playlistSuggestFor(userId: String): PlaylistSuggestRepository = DemoPlaylistSuggestRepository()

    /** Deletions that started on this device, and the one way to run them. */
    val deletionRecords: DeletionRecords
    val deletion: AccountDeletion

    /** Light or Dark, the person's choice on this device, whoever is signed in. */
    val displayPrefs: DisplayPrefsStore

    /** Opt-in diagnostics & crash reports (off by default). */
    val telemetry: TelemetryService get() = NullTelemetryService
    fun isTelemetryEnabled(): Boolean = false
    fun setTelemetryEnabled(enabled: Boolean): Boolean = !enabled

    /** For work that must finish although the screen that asked for it is gone (the last sign-out, a deletion). */
    val appScope: CoroutineScope

    /** The signed-in user’s inbox. The API keys notifications by token subject. */
    fun notificationsFor(userId: String): NotificationsRepository? = null

    /** FCM registration for the active account (`E22`). Null without Firebase config, and in tests. */
    val push: PushRegistration? get() = null

    /** The stream this device sends. It belongs to the app, not to a page or an account's screen. Null: no camera streaming here. */
    val live: LiveSession? get() = null

    /** The live streams [userId] may manage. */
    fun liveRepositoryFor(userId: String): StudioLiveRepository? = null

    /** The channel teams and invitations [userId] may see. Null hides both. */
    fun teamRepositoryFor(userId: String): ChannelTeamRepository? = null

    /** Channel collaborations as [userId]. Null hides them. */
    fun collaborationsFor(userId: String): CollaborationsRepository? = null

    fun pushLocale(): String = Locale.getDefault().toLanguageTag()

    /** Drops what is held for a signed-out account. */
    fun forget(userId: String)
}
