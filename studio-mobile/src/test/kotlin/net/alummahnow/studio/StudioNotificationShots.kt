package net.alummahnow.studio

import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import java.util.TimeZone
import net.alummahnow.core.bridge.notifications.NotificationBadge
import net.alummahnow.core.bridge.notifications.NotificationEntry
import net.alummahnow.core.bridge.studio.StudioChannel
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.studio.content.ContentActions
import net.alummahnow.feature.studio.content.ContentScreen
import net.alummahnow.feature.studio.content.ContentUiState
import net.alummahnow.feature.viewer.notifications.NotificationsSheet
import net.alummahnow.fixtures.BrandChannel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class StudioNotificationShots {
    @get:Rule val compose = createComposeRule()

    private val identity = StudioChannel(
        BrandChannel.CHANNEL_ID,
        BrandChannel.NAME_EN,
        mapOf("ar" to BrandChannel.NAME_AR),
        handle = BrandChannel.HANDLE,
        isMain = true
    )
    private val actions = ContentActions(
        onStatus = {}, onQuery = {}, onPickSuggestion = {}, onToggle = {}, onSelectAll = {}, onClearSelection = {}, onEdit = {},
        onBulkEdit = {}, onDelete = {}, onRestore = {}, onDeleteForever = {}, onRetry = {}, onLoadMore = {}
    )

    private fun frames(device: Device, locale: StoreLocale, mode: ThemeMode) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${device.qualifiers}")
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            captureFrames("notifications_${device.name.lowercase()}_${locale.name.lowercase()}_${mode.name.lowercase()}", mode)
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    private fun captureFrames(name: String, mode: ThemeMode) {
        val repo = FakeStudioNotifications().apply {
            items = listOf(
                entry("ready", "uploadReady", true, "2026-12-01T14:10:00Z", BrandChannel.kahf),
                entry("comment", "newComment", true, "2026-12-01T12:40:00Z", BrandChannel.tafsir),
                entry("live", "liveStarted", false, "2026-12-01T11:00:00Z", BrandChannel.khutbah)
            )
            count = NotificationBadge(unreadCount = 2, unseenCount = 2)
        }
        var count by mutableStateOf(0)
        compose.setContent {
            AunTheme(mode = mode) {
                WithFixtureImages {
                    var open by remember { mutableStateOf(false) }
                    Shell(badge = count, onNotifications = { open = true })
                    if (open) {
                        NotificationsSheet(
                            repository = repo,
                            quietHoursEnabled = false,
                            onBadgeChange = { count = it },
                            onOpenAction = { _, _ -> open = false },
                            onDismiss = { open = false }
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("studio-notifications").assertIsDisplayed()
        compose.onNodeWithTag("studio-notifications-badge", useUnmergedTree = true).assertDoesNotExist()
        captureScreenRoboImage("src/test/screenshots/${name}_no_badge.png")
        compose.runOnIdle { count = repo.count.visibleCount }
        compose.onNodeWithTag("studio-notifications-badge", useUnmergedTree = true).assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/$name.png")
        compose.onNodeWithTag("studio-notifications").performClick()
        compose.onNodeWithTag("notification-ready").assertIsDisplayed()
        compose.onNodeWithTag("notification-live").assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/${name}_inbox.png")
    }

    /** The inbox of a creator whose channel reads comments first. */
    private fun waitingComments(device: Device, locale: StoreLocale) {
        RuntimeEnvironment.setQualifiers("${locale.qualifier}-${device.qualifiers}")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        val repo = FakeStudioNotifications().apply {
            items = listOf(
                entry("video", "videoCommentHeld", true, "2026-12-01T14:10:00Z", BrandChannel.kahf),
                entry("post", "postCommentHeld", true, "2026-12-01T12:40:00Z", BrandChannel.tafsir),
                entry("edit", "commentEditHeld", false, "2026-12-01T11:00:00Z", BrandChannel.khutbah)
            )
        }
        try {
            compose.setContent {
                AunTheme(mode = ThemeMode.DARK) {
                    WithFixtureImages {
                        Shell(badge = 2, onNotifications = {})
                        NotificationsSheet(
                            repository = repo,
                            quietHoursEnabled = false,
                            onBadgeChange = {},
                            onOpenAction = { _, _ -> },
                            onDismiss = {}
                        )
                    }
                }
            }
            compose.onNodeWithTag("notification-edit").assertIsDisplayed()
            captureScreenRoboImage(
                "src/test/screenshots/notifications_waiting_comments_${device.name.lowercase()}_${locale.name.lowercase()}_dark.png"
            )
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    @Composable
    private fun Shell(badge: Int, onNotifications: () -> Unit) {
        val wide = LocalConfiguration.current.screenWidthDp.dp >= RAIL_BREAKPOINT
        Scaffold(topBar = {
            StudioTopBar(
                title = stringResource(StudioTab.CONTENT.label),
                identity = identity,
                railAligned = wide,
                onAccount = {},
                notificationBadgeCount = badge,
                onNotifications = onNotifications
            )
        }) { padding ->
            StudioHome(
                studioTabs(UserFeatures(setOf(UserFeatures.UPLOAD)), analyticsVisible = true),
                StudioTab.CONTENT,
                onSelect = {},
                modifier = Modifier.padding(padding)
            ) {
                ContentScreen(ContentUiState(videos = StudioLibrary.published, loading = false, softDelete = false), actions)
            }
        }
    }

    private fun entry(id: String, key: String, unread: Boolean, created: String, video: BrandChannel.ChannelVideo) = NotificationEntry(
        id = id,
        category = "activity",
        notificationType = "info",
        notificationKey = key,
        isUnread = unread,
        createdAtMs = Instant.parse(created).toEpochMilli(),
        params = mapOf(
            "videoTitle_en" to video.en,
            "videoTitle_ar" to video.ar,
            "channelName_en" to BrandChannel.NAME_EN,
            "channelName_ar" to BrandChannel.NAME_AR
        ),
        actionUrl = "/video/${video.id}"
    )

    private enum class Device(val qualifiers: String) {
        PHONE(StoreDevice.PHONE.qualifiers),
        FOLDABLE("w720dp-h800dp-port-xhdpi"),
        TABLET(StoreDevice.TABLET_10.qualifiers)
    }

    @Test fun waitingCommentsPhoneEn() = waitingComments(Device.PHONE, StoreLocale.EN)

    @Test fun waitingCommentsPhoneAr() = waitingComments(Device.PHONE, StoreLocale.AR)

    @Test fun waitingCommentsTabletEn() = waitingComments(Device.TABLET, StoreLocale.EN)

    @Test fun waitingCommentsTabletAr() = waitingComments(Device.TABLET, StoreLocale.AR)

    @Test fun phoneEnLight() = frames(Device.PHONE, StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun phoneEnDark() = frames(Device.PHONE, StoreLocale.EN, ThemeMode.DARK)

    @Test fun phoneArLight() = frames(Device.PHONE, StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun phoneArDark() = frames(Device.PHONE, StoreLocale.AR, ThemeMode.DARK)

    @Test fun foldableEnLight() = frames(Device.FOLDABLE, StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun foldableEnDark() = frames(Device.FOLDABLE, StoreLocale.EN, ThemeMode.DARK)

    @Test fun foldableArLight() = frames(Device.FOLDABLE, StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun foldableArDark() = frames(Device.FOLDABLE, StoreLocale.AR, ThemeMode.DARK)

    @Test fun tabletEnLight() = frames(Device.TABLET, StoreLocale.EN, ThemeMode.LIGHT)

    @Test fun tabletEnDark() = frames(Device.TABLET, StoreLocale.EN, ThemeMode.DARK)

    @Test fun tabletArLight() = frames(Device.TABLET, StoreLocale.AR, ThemeMode.LIGHT)

    @Test fun tabletArDark() = frames(Device.TABLET, StoreLocale.AR, ThemeMode.DARK)
}
