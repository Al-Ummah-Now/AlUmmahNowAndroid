package net.alummahnow.feature.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import net.alummahnow.core.bridge.model.VideoFeedPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A feed whose answers come when the test says so. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class VideoFeedTest {
    @get:Rule val compose = createComposeRule()

    private val asked = mutableListOf<Pair<String?, CompletableDeferred<VideoFeedPage>>>()
    private lateinit var feed: VideoFeedState

    private fun show() = compose.setContent {
        feed = rememberVideoFeed("source") { cursor ->
            CompletableDeferred<VideoFeedPage>().also { asked += cursor to it }.await()
        }
    }

    private fun answer(page: VideoFeedPage) {
        compose.runOnIdle { asked.last().second.complete(page) }
        compose.waitForIdle()
    }

    @Test fun `a refresh during More keeps its spinner until its own answer`() {
        show()
        answer(VideoFeedPage(sampleVideos.take(1), "next"))
        compose.runOnIdle { feed.loadMore() }
        compose.runOnIdle { feed.refresh() }
        compose.runOnIdle {
            assertEquals(listOf(null, "next", null), asked.map { it.first })
            assertTrue("it is still read", feed.isRefreshing)
        }
        answer(VideoFeedPage(sampleVideos.drop(1).take(1)))
        compose.runOnIdle {
            assertFalse(feed.isRefreshing)
            assertFalse(feed.loading)
            assertEquals(sampleVideos.drop(1).take(1), feed.videos)
        }
    }
}
