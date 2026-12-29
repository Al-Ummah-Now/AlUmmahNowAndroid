package net.alummahnow.feature.studio.collab

import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import coil3.compose.rememberAsyncImagePainter
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.time.Instant
import net.alummahnow.core.bridge.studio.CollaborationAudience
import net.alummahnow.core.bridge.studio.CollaborationPreview
import net.alummahnow.core.bridge.studio.CollaborationSettings
import net.alummahnow.core.bridge.studio.CollaborationState
import net.alummahnow.core.bridge.studio.CollaborationsView
import net.alummahnow.core.bridge.studio.Collaborators
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.design.theme.ThemeMode
import net.alummahnow.feature.collaborations.CollaborationNotice
import net.alummahnow.feature.collaborations.CollaborationSettingsActions
import net.alummahnow.feature.collaborations.CollaborationSettingsScreen
import net.alummahnow.feature.collaborations.CollaborationSettingsUiState
import net.alummahnow.feature.collaborations.CollaborationsActions
import net.alummahnow.feature.collaborations.CollaborationsScreen
import net.alummahnow.feature.collaborations.CollaborationsUiState
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.collaborations.PreviewState
import net.alummahnow.feature.collaborations.R as CollaborationsR
import net.alummahnow.feature.studio.FIXTURE_THUMBS
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.WithFixtureImages
import net.alummahnow.feature.studio.analytics.SharedAnalyticsScreen
import net.alummahnow.feature.studio.analytics.SharedAnalyticsUiState
import net.alummahnow.feature.studio.edit.CollaboratorsActions
import net.alummahnow.feature.studio.edit.EditForm
import net.alummahnow.feature.studio.edit.VideoEditScreen
import net.alummahnow.feature.studio.edit.VideoEditUiState
import net.alummahnow.feature.tags.WithTagHelp
import net.alummahnow.fixtures.CollabFixture
import net.alummahnow.fixtures.CollabFixture.collaboration
import net.alummahnow.fixtures.CollabFixture.invited
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Collaborations in Studio: the field of the edit page in every state, invitations, joined videos, and the settings. */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class CollaborationShotsTest(private val frame: String) {
    @get:Rule val compose = createComposeRule()

    private val isArabic = frame.startsWith("ar")

    private fun shoot(name: String, height: Int = 891, act: () -> Unit = {}, content: @Composable () -> Unit) {
        val screen = if (frame.endsWith("tablet")) "w1280dp-h${maxOf(height, 800)}dp-xhdpi" else "w411dp-h${height}dp-port-xhdpi"
        RuntimeEnvironment.setQualifiers("${if (isArabic) Lang.AR.qualifier else Lang.EN.qualifier}-$screen")
        Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        compose.setContent {
            AunTheme(mode = if ("dark" in frame) ThemeMode.DARK else ThemeMode.LIGHT) {
                CompositionLocalProvider(LocalNowMs provides { NOW }) {
                    WithFixtureImages {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
                    }
                }
            }
        }
        compose.waitForIdle()
        act()
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        captureScreenRoboImage("src/test/screenshots/collab_${name}_$frame.png")
    }

    // --- The field on the edit page ---

    private val saved = Collaborators(
        "r1",
        10,
        listOf(
            invited(CollabFixture.nur, CollaborationState.ACCEPTED, analytics = true),
            invited(CollabFixture.seerah, CollaborationState.WAITING),
            invited(CollabFixture.recitations, CollaborationState.DECLINED),
            invited(CollabFixture.kitchen, CollaborationState.EXPIRED),
            invited(CollabFixture.young, CollaborationState.WITHDRAWN)
        )
    )

    private fun edit(
        name: String,
        input: CollaboratorsInput,
        madeForKids: Boolean = false,
        error: Int? = null,
        height: Int = 1_700,
        act: () -> Unit = {}
    ) = shoot(name, height, act) {
        val title = if (isArabic) "مقدمة في التفسير" else "Introduction to Tafsir"
        val form = EditForm(title, "", true, "quran_tafsir", if (isArabic) "ar" else "en", TagInput(listOf("tafsir")))
        val state = VideoEditUiState(
            loading = false,
            original = form,
            form = form,
            video = StudioVideo("v1", title, madeForKids = madeForKids),
            collaborators = input,
            error = error
        )
        WithTagHelp(TagServer(), "c1") {
            VideoEditScreen(state, {}, {}, {}, {}, collaborators = CollaboratorsActions({}, "evening", { emptyList() }, {}))
        }
    }

    @Test fun field() = edit("field", CollaboratorsInput.of(saved))

    @Test fun fieldEmpty() = edit("field_empty", CollaboratorsInput(), height = 1_100)

    @Test fun fieldRefused() = edit(
        "field_refused",
        CollaboratorsInput.of(saved.copy(channels = saved.channels.take(2))).add(CollabFixture.kitchen)
            .afterSave(saved.copy(channels = saved.channels.take(2)), setOf("kitchen")),
        error = CollaborationsR.string.collab_not_invited,
        height = 1_400
    )

    @Test fun fieldFullKids() = edit(
        "field_full_kids",
        CollaboratorsInput.of(saved.copy(limit = 3, channels = saved.channels.take(2))).add(CollabFixture.recitations),
        madeForKids = true,
        height = 1_400
    )

    @Test fun fieldMenu() = edit("field_menu", CollaboratorsInput.of(saved.copy(channels = saved.channels.take(2))), height = 1_300) {
        compose.onNodeWithTag("collab-menu-seerah").performScrollTo().performClick()
    }

    @Test fun fieldFailed() = edit("field_failed", CollaboratorsInput(status = CollaboratorsInput.Status.FAILED), height = 1_100)

    // --- Invitations and joined videos ---

    private fun thumb(name: String) = "$FIXTURE_THUMBS$name.jpg"

    private val invitations = listOf(
        collaboration(
            "i1",
            item = CollabFixture.item("v1", "Introduction to Tafsir", "مقدمة في التفسير", thumb("tafsir"))
        ),
        collaboration(
            "i2",
            from = CollabFixture.kitchen,
            item = CollabFixture.item("v2", "Tafsir of Surah Al-Kahf, part 2", "تفسير سورة الكهف، الجزء الثاني", thumb("kahf2"), 2_340.0)
                .copy(scheduledFor = "2027-01-02T18:00:00Z"),
            expiresAt = "2026-12-28T20:00:00Z"
        )
    )

    private val joined = listOf(
        collaboration(
            "j1",
            CollaborationState.ACCEPTED,
            item = CollabFixture.item(
                "v3",
                "Fiqh of Prayer",
                "فقه الصلاة",
                thumb("fiqh"),
                3_725.0
            ).copy(publishedAt = "2026-09-04T10:00:00Z")
        ),
        collaboration(
            "j2",
            CollaborationState.ACCEPTED,
            from = CollabFixture.recitations,
            item = CollabFixture.item("v4", "Surat Al-Kahf recitation", "تلاوة سورة الكهف", thumb("kahf"), 2_710.0)
                .copy(publishedAt = "2026-09-07T10:00:00Z")
        )
    )

    private val actions = CollaborationsActions({}, {}, {}, {}, {}, {}, { _, _ -> }, {}, {})

    @Composable
    private fun List(state: CollaborationsUiState) = CollaborationsScreen(state, actions, player = { _, _ ->
        Image(
            rememberAsyncImagePainter(thumb("tafsir")),
            null,
            Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            contentScale = ContentScale.Crop
        )
    })

    private val ready = CollaborationsUiState(status = CollaborationsUiState.Status.READY, items = invitations, waiting = 2)
    private val joinedState = ready.copy(view = CollaborationsView.JOINED, items = joined)

    @Test fun invitations() = shoot("invitations", 1_250) { List(ready) }

    @Test fun invitationsRead() = shoot("invitations_read", 1_350) {
        List(ready.copy(items = listOf(invitations[0].copy(canAnswer = false), invitations[1].copy(item = null))))
    }

    @Test fun joined() = shoot("joined", 1_250) { List(joinedState) }

    @Test fun empty() = shoot("empty") { List(ready.copy(items = emptyList(), waiting = 0)) }

    @Test fun accepted() = shoot("accepted") {
        List(
            ready.copy(
                items = invitations.drop(1),
                waiting = 1,
                notice = CollaborationNotice(CollaborationsR.string.collab_accepted_notice, false, invitations[0])
            )
        )
    }

    @Test fun preview() = shoot("preview") {
        List(
            ready.copy(
                opened = invitations[0],
                preview = PreviewState.Loaded(CollaborationPreview("https://x.example.org/v.m3u8"), emptyMap())
            )
        )
    }

    @Test fun decline() = shoot("decline", act = {
        compose.onNodeWithTag("collab-decline-i1").performScrollTo().performClick()
    }) { List(ready) }

    @Test fun leave() = shoot("leave", act = {
        compose.onNodeWithTag("collab-leave-j1").performScrollTo().performClick()
    }) { List(joinedState) }

    @Test fun joinedShared() = shoot("joined_shared", 1_250) {
        List(joinedState.copy(items = listOf(joined[0].copy(analytics = true), joined[1])))
    }

    // --- The numbers of a joined video ---

    private fun numbers(name: String, state: SharedAnalyticsUiState, height: Int = 891) = shoot(name, height) {
        SharedAnalyticsScreen(state, {}, {}, {})
    }

    @Test fun analytics() = numbers("analytics", SharedAnalyticsUiState(data = SharedNumbers.full), height = 2_700)

    @Test fun analyticsNew() = numbers("analytics_new", SharedAnalyticsUiState(data = SharedNumbers.new), height = 1_700)

    @Test fun analyticsEnded() = numbers("analytics_ended", SharedAnalyticsUiState(hasEnded = true))

    @Test fun analyticsFailed() = numbers(
        "analytics_failed",
        SharedAnalyticsUiState(error = net.alummahnow.design.R.string.aun_error_network)
    )

    // --- Settings ---

    @Test fun settings() = shoot("settings", 1_250) {
        val settings = CollaborationSettings(true, CollaborationAudience.ANYONE, listOf(CollabFixture.kitchen, CollabFixture.young))
        CollaborationSettingsScreen(
            CollaborationSettingsUiState(settings, whoCanInvite = CollaborationAudience.SUBSCRIBED, allowed = setOf("young")),
            CollaborationSettingsActions({}, {}, {}, {}, {}, {}),
            {}
        )
    }

    companion object {
        private val NOW = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun frames(): List<String> = listOf("en_dark_phone", "ar_dark_phone", "ar_light_phone", "en_dark_tablet", "ar_dark_tablet")
    }
}
