package net.alummahnow.feature.studio.edit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import java.time.ZoneId
import java.time.ZonedDateTime
import net.alummahnow.core.bridge.studio.ContentStatus
import net.alummahnow.core.bridge.studio.StudioPlaylist
import net.alummahnow.core.bridge.studio.StudioVideo
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.core.bridge.studio.VideoSchedule
import net.alummahnow.design.theme.AunTheme
import net.alummahnow.feature.collaborations.CollaboratorsInput
import net.alummahnow.feature.studio.Lang
import net.alummahnow.feature.studio.R
import net.alummahnow.feature.tags.WithTagHelp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A page has one Save and it is the last thing on it: nothing the edit page can show comes after it. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SaveEndsEditPageTest(private val lang: String, private val screen: String, private val fontScale: Float) {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Africa/Cairo")
    private val form = EditForm("Introduction to Tafsir", "", false, "quran_tafsir", "en", TagInput(listOf("tafsir")))

    /** The page with every part it can have, as far as they go together. */
    private val full = VideoEditUiState(
        loading = false,
        original = form,
        form = form.copy(title = "Tafsir"),
        saved = true,
        error = R.string.studio_playlists_save_failed,
        video = StudioVideo("v1", "Introduction to Tafsir"),
        collaborators = CollaboratorsInput(),
        publishTime = PublishTimeInput(
            VideoSchedule("2026-12-25T18:00:00Z"),
            note = EditNote(R.string.studio_first_terms_required, isError = true, needsTerms = true)
        ),
        playlists = PlaylistsInput(
            listOf(StudioPlaylist("p1", "Tafsir series", true)),
            note = EditNote(R.string.studio_playlists_create_failed, isError = true)
        )
    )

    private fun open(state: VideoEditUiState) {
        RuntimeEnvironment.setQualifiers("$lang-$screen")
        RuntimeEnvironment.setFontScale(fontScale)
        compose.setContent {
            AunTheme {
                WithTagHelp(TagServer(), "c1") {
                    VideoEditScreen(
                        state,
                        {},
                        {},
                        {},
                        {},
                        onUploadAgain = {},
                        collaborators = CollaboratorsActions({}, "c1", { emptyList() }, {}),
                        publishTime = PublishTimeActions({ ZonedDateTime.of(2026, 11, 21, 9, 0, 0, 0, zone) }, zone = zone),
                        playlists = PlaylistsActions("v1")
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val SemanticsNode.bottom get() = positionInRoot.y + size.height
    private val SemanticsNode.name get() = config.getOrNull(SemanticsProperties.TestTag)
        ?: config.getOrNull(SemanticsProperties.Text)?.joinToString()

    /** Whatever is read or pressed: words, fields and controls. */
    private val content = SemanticsMatcher("shows or does something") {
        SemanticsProperties.Text in it.config ||
            SemanticsProperties.EditableText in it.config ||
            SemanticsProperties.ProgressBarRangeInfo in it.config ||
            SemanticsActions.OnClick in it.config
    }

    private fun assertSaveIsLast(vararg shown: String) {
        shown.forEach { compose.onNodeWithTag(it, useUnmergedTree = true).assertExists() }
        val save = compose.onNodeWithTag("edit-save").fetchSemanticsNode()
        val others = compose.onAllNodes(content).fetchSemanticsNodes().filter { it.id != save.id }
        assertTrue("the page is empty", others.size > shown.size)
        assertEquals("after Save", emptyList<String?>(), others.filter { it.bottom > save.positionInRoot.y }.map { it.name })
        compose.onNodeWithTag("edit-save").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun withEverythingOnThePage() {
        open(full)
        assertSaveIsLast(
            "edit-schedule-submit",
            "edit-schedule-cancel",
            "edit-schedule-terms",
            "edit-playlists-create",
            "edit-playlists-note",
            "edit-saved"
        )
    }

    @Test
    fun withPartsThatDidNotLoad() {
        open(
            full.copy(
                form = form.copy(isPublic = true),
                video = full.video?.copy(
                    status = ContentStatus.FAILED,
                    failureKind = "upload",
                    failureRecovery = "upload_again"
                ),
                collaborators = CollaboratorsInput(status = CollaboratorsInput.Status.FAILED),
                publishTime = PublishTimeInput(),
                playlists = PlaylistsInput(loadFailed = true)
            )
        )
        assertSaveIsLast("edit-upload-again-button", "edit-schedule-public", "edit-playlists-retry")
    }

    @Test
    fun theSectionsAreBesideWhatTheyAreAbout() {
        open(full)
        fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y
        val order = listOf("edit-public-false", "edit-schedule", "edit-category", "edit-tags", "edit-playlists", "edit-save")
        assertEquals(order, order.sortedBy(::top))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1} {2}")
        fun screens() = listOf(Lang.EN, Lang.AR).flatMap { lang ->
            listOf(
                arrayOf<Any>(lang.qualifier, "w411dp-h891dp-port-xhdpi", 1f),
                arrayOf<Any>(lang.qualifier, "w411dp-h891dp-port-xhdpi", 2f),
                arrayOf<Any>(lang.qualifier, "w1280dp-h800dp-xhdpi", 1f)
            )
        }
    }
}
