package net.alummahnow.core.bridge.viewer

import java.util.TimeZone
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.ApiErrorAction
import net.alummahnow.core.ApiErrorBody
import net.alummahnow.core.ApiErrorLanguage
import net.alummahnow.core.AunException
import net.alummahnow.core.PathCall
import net.alummahnow.core.bridge.CoreError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreViewerRepositoryTest {
    private val calls = mutableListOf<PathCall>()

    private fun repository(channelId: String? = null, answer: (PathCall) -> String) = CoreViewerRepository(client = {
        error("no client in tests")
    }, actingChannelId = channelId, executePath = { call ->
        calls += call
        answer(call)
    })

    @Test
    fun `profile setup uses authenticated personal routes and only name and device timezone`() = runTest {
        val repo = repository { "{}" }
        repo.profile()
        assertTrue(runCatching { repo.createProfile("   ") }.exceptionOrNull() is IllegalArgumentException)
        repo.createProfile("  سلمى  ")
        assertEquals(listOf("GET", "POST"), calls.map { it.method })
        assertEquals(listOf("/api/profile", "/api/profiles"), calls.map { it.pathTemplate })
        assertTrue(calls.all { it.authRequired && "channelId" !in it.headers })
        assertEquals("""{"displayName":"سلمى","timezone":"${TimeZone.getDefault().id}"}""", calls.last().bodyJson)
    }

    @Test
    fun `channel requests keep the actor separate from the target`() = runTest {
        val repo = repository("actor") { """{"post":{"id":"created"}}""" }
        repo.setSubscribed("target", true)
        repo.setLiked("video", true)
        assertEquals("created", repo.createTextPost("Salaam"))
        repo.updatePostContent("created", "Edited")
        repo.deletePost("created")
        assertEquals("target", calls.first().pathParams["id"])
        assertTrue(calls.all { it.headers["channelId"] == "actor" })
        assertEquals(listOf("POST", "PUT", "DELETE"), calls.takeLast(3).map { it.method })
        assertTrue(calls.takeLast(3).all { it.pathParams["cid"] == "actor" })
        repo.playlists()
        assertEquals("actor", calls.last().query["channelId"])
        assertFalse(calls.last().query.containsKey("mine"))
        repository { "{}" }.setLiked("video", false)
        assertFalse(calls.last().headers.containsKey("channelId"))
    }

    @Test
    fun `subscribes and reads the bell as the web does`() = runTest {
        val repo = repository { call ->
            when (call.pathTemplate) {
                "/api/channels/{id}/subscriptions" -> """{"success":true,"result":{"isSubscribed":true,"subscriberCount":12}}"""
                "/api/notifications/channels/{id}/bell" -> """{"success":true,"result":{"bell":"all"}}"""
                else -> """{"success":true,"result":{"channelId":"c1","isSubscribed":false,"subscriberCount":11}}"""
            }
        }
        assertEquals(SubscriptionState("c1", false, 11), repo.subscription("c1"))
        assertEquals(SubscriptionState("c1", true, 12), repo.setSubscribed("c1", true))
        assertEquals(BellLevel.ALL, repo.bell("c1"))
        repo.setBell("c1", BellLevel.NONE)

        assertEquals(listOf("GET", "POST", "GET", "PUT"), calls.map { it.method })
        assertEquals(mapOf("id" to "c1"), calls[1].pathParams)
        assertEquals("""{"bell":"none"}""", calls.last().bodyJson)
        assertTrue(calls.all { it.authRequired })
        assertTrue(calls[1].idempotencyKey != null)
    }

    @Test
    fun `the row of subscribed channels is the paged menu, read as the person`() = runTest {
        val repo = repository("acting") {
            """{"success":true,"data":[
                {"id":"ch1","name":"Quran Daily","nameLocalized":{"ar":"القرآن يوميًا"},"avatarUrl":"https://cdn.example/a.jpg","handle":"quran","isLive":true,"hasNew":false},
                {"id":"ch2","name":"","handle":"history","isLive":false,"hasNew":true}],
                "total":42,"page":1,"pageSize":30,"hasMore":true}"""
        }
        val page = repo.subscriptionRow(1)
        assertEquals(42, page.total)
        assertTrue(page.hasMore)
        assertEquals("القرآن يوميًا", page.channels[0].label("ar"))
        assertTrue(page.channels[0].isLive)
        assertEquals("@history", page.channels[1].label("en"))
        assertTrue(page.channels[1].hasNew)
        assertEquals("/api/profile/subscriptions/menu", calls.single().pathTemplate)
        assertEquals(mapOf("page" to "1", "pageSize" to "30"), calls.single().query)
        assertFalse("channelId" in calls.single().headers)
    }

    @Test
    fun `an answer from before the pages is a row of its eight channels`() = runTest {
        val page = repository { """{"success":true,"data":[{"id":"ch1","name":"A"}],"total":9}""" }.subscriptionRow(1)
        assertEquals(9, page.total)
        assertFalse(page.hasMore)
    }

    @Test
    fun `all subscriptions are asked with a sort, and paged by the total`() = runTest {
        val repo = repository {
            """{"success":true,"data":[{"id":"ch1","name":"Quran Daily","handle":"quran","subscribersCount":1200,
                "isLive":false,"hasNew":true,"latestVideoAt":"2026-12-27T10:00:00.000Z"},
                {"id":"ch2","name":"No video","latestVideoAt":null}],
                "total":42,"page":1,"pageSize":24,"counts":{"all":50,"new":3,"live":1}}"""
        }
        val page = repo.subscribedChannels(SubscriptionQuery("qur", SubscriptionFilter.NEW, SubscriptionSort.NAME), "ar", 1)
        assertEquals(SubscriptionCounts(50, 3, 1), page.counts)
        assertEquals(42, page.total)
        // Fewer than a page came, and there is more all the same
        assertTrue(page.hasMore)
        assertEquals("2026-12-27T10:00:00.000Z", page.channels[0].latestVideoAt)
        assertEquals(1200, page.channels[0].subscriberCount)
        assertNull(page.channels[1].latestVideoAt)
        assertEquals(
            mapOf("page" to "1", "pageSize" to "24", "sort" to "name", "filter" to "new", "q" to "qur", "lang" to "ar"),
            calls.single().query
        )
        repo.subscribedChannels(SubscriptionQuery(), "en", 2)
        assertFalse("q" in calls.last().query)
        assertEquals("activity", calls.last().query["sort"])
    }

    @Test
    fun `an unsubscribe goes for every identity, and Undo brings each and the bell back`() = runTest {
        val repo = repository("acting") {
            """{"success":true,"result":{"channelId":"ch1","isSubscribed":false,"subscriberCount":1199,
                "unsubscribed":["me","mine"],"bell":"none"}}"""
        }
        val removed = repo.unsubscribeEverywhere("ch1")
        assertEquals(RemovedSubscription(listOf("me", "mine"), BellLevel.NONE), removed)
        assertEquals(mapOf("scope" to "all"), calls.single().query)
        assertFalse("channelId" in calls.single().headers)
        calls.clear()
        repo.resubscribe("ch1", removed)
        assertEquals(listOf("POST", "POST", "PUT"), calls.map { it.method })
        assertEquals(listOf(null, "mine", null), calls.map { it.headers["channelId"] })
        assertEquals("""{"bell":"none"}""", calls.last().bodyJson)
        calls.clear()
        // Highlights is what a new subscription has
        repo.resubscribe("ch1", removed.copy(identities = listOf("me"), bell = BellLevel.HIGHLIGHTS))
        assertEquals(listOf("POST"), calls.map { it.method })
    }

    @Test
    fun `an unsubscribe on a server that does not say who is undone for the person`() = runTest {
        val repo = repository { """{"success":true,"result":{"channelId":"ch1","isSubscribed":false}}""" }
        assertEquals(RemovedSubscription(), repo.unsubscribeEverywhere("ch1"))
    }

    @Test
    fun `approves a held comment and asks for a video's download as the website does`() = runTest {
        val repo = repository { call ->
            when (call.pathTemplate) {
                "/api/v1/videos/{id}/downloads" ->
                    """{"videoId":"v1","r2Rev":"r1","media":{"url":"https://cdn.example/dl/v1/r1/a.mp4","bytes":2048,"rung":"480p"}}"""
                else -> """{"success":true}"""
            }
        }
        repo.approveComment("v1", "c9", "3f2a")
        assertEquals(VideoDownloadLink("https://cdn.example/dl/v1/r1/a.mp4", 2048), repo.videoDownload("v1"))

        assertEquals("/api/videos/{id}/comments/{cid}/approve", calls[0].pathTemplate)
        assertEquals(mapOf("id" to "v1", "cid" to "c9"), calls[0].pathParams)
        assertEquals(mapOf("textVersion" to "3f2a"), calls[0].query)
        assertEquals("POST", calls[1].method)
        assertEquals("""{"disposition":"attachment"}""", calls[1].bodyJson)
        assertTrue(calls.all { it.authRequired })
    }

    @Test
    fun `an approval of a text the writer changed is refused with its code`() = runTest {
        val repo = repository { throw AunException.Conflict("text_changed", "") }
        val error = runCatching { repo.approveComment("v1", "c9", "3f2a") }.exceptionOrNull()
        assertEquals(ViewerRejected.TEXT_CHANGED, (error as ViewerRejected).code)
    }

    @Test
    fun `waiting comments and edits come with their state`() = runTest {
        val repo = repository { call ->
            when (call.method to call.pathTemplate) {
                "GET" to "/api/videos/{id}/comments" ->
                    """{"success":true,"result":{"total":2,"nextCursor":null,"comments":[
                    {"id":"held","text":"New","author":{"userId":"u2"},"isHeld":true,"textVersion":"3f2a"},
                    {"id":"edited","text":"Mine, changed","author":{"userId":"u1"},"isHeld":false,"isEditHeld":true}]}}"""
                "PUT" to "/api/videos/{id}/comments/{cid}" ->
                    """{"success":true,"result":{"comment":{"id":"edited","text":"Mine","isEdited":true,"isEditHeld":true}}}"""
                "PUT" to "/api/community/channels/{cid}/posts/{pid}/comments/{id}" ->
                    """{"success":true,"comment":{"id":"p1","content":"Mine","isEdited":true,"isHeld":false,"isEditHeld":true}}"""
                else -> """{"comments":[{"id":"p1","content":"A & B","isHeld":true},{"id":"p2","content":"C"}]}"""
            }
        }
        val (held, edited) = repo.comments("v1", CommentSort.TOP, null).comments
        assertEquals(listOf(true, false, "3f2a"), listOf(held.isHeld, held.isEditHeld, held.textVersion))
        assertEquals(listOf(false, true, null), listOf(edited.isHeld, edited.isEditHeld, edited.textVersion))
        assertEquals(SavedCommentEdit("Mine", isEditHeld = true), repo.editComment("v1", "edited", "Mine"))
        assertEquals(SavedCommentEdit("Mine", isEditHeld = true), repo.editPostComment("c1", "post", "p1", "Mine"))
        assertEquals(listOf(true, false), repo.postComments("c1", "post", CommentSort.TOP, null).comments.map { it.isHeld })
    }

    @Test
    fun `a download answer without a web address is refused`() = runTest {
        val repo = repository { """{"videoId":"v1","media":{"url":"javascript:alert(1)"}}""" }
        val error = runCatching { repo.videoDownload("v1") }.exceptionOrNull()
        assertEquals("invalid_response", (error as ViewerRejected).code)
    }

    @Test
    fun `reads liked state from the video's likes for this account`() = runTest {
        val repo = repository {
            """{"id":"v1","likesCount":4,"commentsCount":2,"commentSettings":"held","likes":[{"channelId":"u1"},{"channelId":"u2"}]}"""
        }
        assertEquals(VideoReaction(true, 4, 2, CommentSettings.HELD), repo.reaction("v1", "u1"))
        assertFalse(repo.reaction("v1", "u9").liked)
    }

    @Test
    fun `liked and watch later carry views and the publish date, or the upload date without one`() = runTest {
        val repo = repository {
            """{"success":true,"result":{"items":[
            {"id":"v1","title":"One","views":1200,"dateCreated":"2026-12-01T10:00:00Z","publishedAt":"2026-12-02T10:00:00Z"},
            {"id":"v2","title":"Two","views":0,"dateCreated":"2026-12-01T10:00:00Z","publishedAt":null},
            {"id":"v3","title":"Three"}]}}"""
        }
        val expected = listOf(1200L to "2026-12-02T10:00:00Z", 0L to "2026-12-01T10:00:00Z", null to null)
        assertEquals(expected, repo.liked(null).items.map { it.views to it.publishedAt })
        assertEquals(expected, repo.watchLater(null).items.map { it.views to it.publishedAt })
    }

    @Test
    fun `saves to playlists and creates one with the video`() = runTest {
        val repo = repository { call ->
            when {
                call.pathTemplate == "/api/playlists" && call.method == "GET" ->
                    """{"cursor":null,"data":[{"id":"p1","title":"Later","videosCount":2,"visibility":"private","videos":["v1","v2"]}]}"""
                call.pathTemplate == "/api/playlists" ->
                    """{"success":true,"result":{"playlist":{"id":"p2","title":"New","visibility":"unlisted","videosCount":1}}}"""
                else -> """{"success":true}"""
            }
        }
        val list = repo.playlists().single()
        assertEquals(setOf("v1", "v2"), list.videoIds)
        assertEquals(PlaylistVisibility.PRIVATE, list.visibility)
        repo.setInPlaylist("p1", "v3", true)
        repo.setInPlaylist("p1", "v1", false)
        val created = repo.createPlaylist("New", PlaylistVisibility.UNLISTED, "v3")

        assertEquals(mapOf("mine" to "true", "limit" to "50"), calls[0].query)
        assertEquals("""{"videoId":"v3"}""", calls[1].bodyJson)
        assertEquals("/api/playlists/{id}/videos/{videoId}", calls[2].pathTemplate)
        assertEquals("""{"title":"New","visibility":"unlisted","videos":["v3"]}""", calls[3].bodyJson)
        assertEquals(setOf("v3"), created.videoIds)
    }

    @Test
    fun `records the first watch when progress was not recorded yet`() = runTest {
        val repo = repository { call ->
            if (call.pathTemplate.endsWith("/progress")) """{"success":true,"recorded":false}""" else """{"success":true}"""
        }
        repo.recordProgress("v1", 30, 600)
        assertEquals(listOf("/api/watch-history/{id}/progress", "/api/watch-history"), calls.map { it.pathTemplate })
        assertEquals("""{"videoId":"v1","progress":30,"duration":600}""", calls.last().bodyJson)
    }

    @Test
    fun `reads the saved position and the autoplay switch as the web does`() = runTest {
        val repo = repository { call ->
            when (call.pathTemplate) {
                "/api/watch-history/{id}/progress" -> """{"videoId":"v1","progress":312.5,"duration":2700,"completed":false}"""
                else -> """{"autoplayNext":false}"""
            }
        }
        assertEquals(SavedProgress(312.5, 2700.0, false), repo.savedProgress("v1"))
        assertEquals(false, repo.autoplayNext())
        repo.setAutoplayNext(true)
        assertEquals(listOf("GET", "GET", "PUT"), calls.map { it.method })
        assertEquals("/api/profile/playback", calls.last().pathTemplate)
        assertEquals("""{"autoplayNext":true}""", calls.last().bodyJson)
    }

    @Test
    fun `a video never watched has no saved position`() = runTest {
        assertNull(repository { """{"videoId":"v1","progress":null,"duration":0}""" }.savedProgress("v1"))
    }

    @Test
    fun `a paused history records nothing more`() = runTest {
        val repo = repository { """{"success":true,"recorded":false,"paused":true}""" }
        repo.recordProgress("v1", 30, 600)
        assertEquals(1, calls.size)
    }

    @Test
    fun `reads history pages with progress and the next cursor`() = runTest {
        val repo = repository {
            """{"entries":[{"videoId":"v1","videoTitle":"One","percentageWatched":50,"lastWatchedAt":"2026-12-01T10:00:00Z"}],
               "total":3,"hasMore":true,"cursor":"c2"}"""
        }
        val page = repo.history(null)
        assertEquals("c2", page.nextCursor)
        assertEquals(0.5f, page.items.single().progress)
        assertEquals(3, page.total)
    }

    @Test
    fun `reads, posts and likes video comments`() = runTest {
        val comment = """{"id":"k1","userId":"u1","text":"Hi","dateCreated":"2026-12-01T10:00:00Z","likesCount":1,
            "repliesCount":2,"isLiked":false,"isEdited":true,"author":{"userId":"u1","displayName":"Salma"}}"""
        val repo = repository { call ->
            when {
                call.method == "GET" ->
                    """{"success":true,"result":{"comments":[$comment],"nextCursor":"n","total":5,"commentSettings":"on"}}"""
                call.pathTemplate.endsWith("/likes") -> """{"success":true,"result":{"likesCount":2,"isLiked":true}}"""
                else -> """{"success":true,"result":{"comment":$comment}}"""
            }
        }
        val page = repo.comments("v1", CommentSort.TOP, null)
        val first = page.comments.single()
        assertTrue(first.isMine("u1"))
        assertEquals("Salma", first.author.displayName)
        assertEquals(mapOf("limit" to "20", "sort" to "top"), calls[0].query)
        repo.postComment("v1", "Hello", parentId = "k1")
        assertEquals("""{"text":"Hello","parentCommentId":"k1"}""", calls[1].bodyJson)
        assertEquals(2L, repo.setCommentLiked("v1", "k1", true))
    }

    @Test
    fun `reads chat permissions and sends with the server's limits`() = runTest {
        val repo = repository { call ->
            if (call.method == "GET") {
                """{"success":true,"result":{"canModerate":false,"chat":{"enabled":true,"canPost":true,"slowModeSeconds":10,"subscribersOnly":false}}}"""
            } else {
                """{"success":true,"result":{"message":{"id":"m1","text":"Salam","offsetMs":1500,"authorName":"Salma","userId":"u1"}}}"""
            }
        }
        val permissions = repo.chatPermissions("s1")
        assertEquals(10_000L, permissions.minGapMs)
        assertEquals("m1", repo.sendChat("s1", "Salam").id)
    }

    @Test
    fun `reads a community post and votes`() = runTest {
        val repo = repository { call ->
            when (call.pathTemplate) {
                "/api/community/posts/{id}" -> """{"id":"p1","channelId":"c1"}"""
                "/api/community/channels/{cid}/posts/{pid}/vote" ->
                    """{"success":true,"results":{"totalVotes":3,
                    "options":[{"id":"option-0","votes":2,"percentage":66.7},{"id":"option-1","votes":1,"percentage":33.3}]}}"""
                else ->
                    """{"id":"p1","channelId":"c1","type":"poll","content":"Q?","likes":2,"comments":0,"createdAt":"2026-12-01T10:00:00Z",
                    "poll":{"question":"Q?","options":[{"id":"option-0","text":"A","votes":1}],"totalVotes":1,"multipleChoice":false},
                    "viewerHasLiked":true,"viewerPollVote":["option-0"]}"""
            }
        }
        val post = repo.post("p1")
        assertEquals(PostType.POLL, post.type)
        assertTrue(post.likedByMe)
        assertEquals(setOf("option-0"), post.poll?.myVotes)
        assertEquals(mapOf("cid" to "c1", "pid" to "p1"), calls[1].pathParams)
        assertEquals(3L, repo.vote("c1", "p1", setOf("option-1"))?.totalVotes)
        assertEquals("""{"optionIds":["option-1"]}""", calls.last().bodyJson)
    }

    @Test
    fun `a video stored without words leaves the subscription feed readable`() = runTest {
        val repo = repository {
            """{"success":true,"data":[{"id":"v1","title":"One","description":null,"thumbnailUrl":"","views":0,"channelId":""},
            {"title":"no id"},{"id":"v3","title":"Three","titleLocalized":{"ar":null}},{"id":"v4","title":"Four"}],"cursor":""}"""
        }
        assertEquals(listOf("v1", "v4"), repo.subscriptionFeed(null).videos.map { it.id })
    }

    @Test
    fun `an answer that cannot be read is a failure, not an account without channels or videos`() = runTest {
        for (answer in listOf("", "<html>Sign in to the network</html>", """{"success":true}""", """{"success":true,"data":null}""")) {
            val repo = repository { answer }
            val reads = listOf<suspend () -> Any>(
                { repo.subscriptionFeed(null) },
                { repo.subscriptionRow(1) },
                { repo.subscribedChannels(SubscriptionQuery(), "en", 1) }
            )
            for (read in reads) assertTrue(answer, runCatching { read() }.exceptionOrNull() is CoreError.Decode)
        }
        val none = repository { """{"success":true,"data":[],"cursor":null}""" }
        assertEquals(emptyList<String>(), none.subscriptionFeed(null).videos.map { it.id })
        assertEquals(0, none.subscriptionRow(1).total)
    }

    @Test
    fun `reports with the moderation route`() = runTest {
        val repo = repository { """{"success":true}""" }
        repo.report(ReportTarget.LIVE_CHAT, "m1", ReportReason.SPAM, " ")
        assertEquals("/api/moderation/reports", calls.single().pathTemplate)
        assertEquals("""{"entityType":"live_chat","entityId":"m1","reason":"spam"}""", calls.single().bodyJson)
    }

    @Test
    fun `merges a resumed export into one document`() = runTest {
        var pass = 0
        val repo = repository {
            pass++
            if (pass == 1) {
                """{"complete":false,"resumeToken":"r1","comments":[{"id":"a"}],"profile":{"id":"u1"}}"""
            } else {
                """{"complete":true,"comments":[{"id":"b"}]}"""
            }
        }
        val export = repo.exportData()
        assertEquals("""{"comments":[{"id":"a"},{"id":"b"}],"profile":{"id":"u1"}}""", export)
        assertEquals(mapOf("resume" to "r1"), calls.last().query)
    }

    @Test
    fun `sends each profile text plain and in both languages`() = runTest {
        val repo = repository { """{"success":true,"result":{"profile":{"id":"u1"}}}""" }
        repo.updateProfile(
            ProfileEdit(
                displayName = LocalText(),
                firstName = LocalText("", "سلمى"),
                lastName = LocalText("Haddad", ""),
                bio = LocalText(" Hello ", "مرحبًا"),
                timezone = "Asia/Amman"
            )
        )
        assertEquals("PUT", calls.single().method)
        assertEquals(
            """{"displayName":"","displayNameLocalized":{"en":"","ar":""},""" +
                """"firstName":"سلمى","firstNameLocalized":{"en":"","ar":"سلمى"},""" +
                """"lastName":"Haddad","lastNameLocalized":{"en":"Haddad","ar":""},""" +
                """"bio":"Hello","bioLocalized":{"en":"Hello","ar":"مرحبًا"},"timezone":"Asia/Amman"}""",
            calls.single().bodyJson
        )
    }

    @Test
    fun `removes a picture with an empty url`() = runTest {
        val repo = repository { """{"success":true,"result":{"profile":{"id":"u1","coverUrl":""}}}""" }
        val profile = repo.removeImage(ProfileImage.COVER)
        assertEquals("""{"coverUrl":""}""", calls.single().bodyJson)
        assertNull(profile.coverUrl)
    }

    @Test
    fun `reads the localized texts the way the web does`() = runTest {
        val repo = repository {
            """{"success":true,"result":{"profile":{"id":"u1","firstName":"سلمى",""" +
                """"firstNameLocalized":{"ar":"سلمى"},"bio":"Hi","bioLocalized":{"en":"Hi","ar":"أهلًا"},""" +
                """"coverUrl":"https://images.example.test/c.jpg","timezone":"Africa/Cairo"}}}"""
        }
        val profile = repo.profile()
        assertEquals(LocalText("", "سلمى"), profile.firstNameText)
        assertEquals(LocalText("Hi", "أهلًا"), profile.bioText)
        assertEquals("https://images.example.test/c.jpg", profile.coverUrl)
        assertEquals("Africa/Cairo", profile.timezone)
    }

    @Test
    fun `keeps the profile's https avatar only`() = runTest {
        val repo = repository {
            """{"success":true,"result":{"profile":{"id":"u1","displayName":"Salma",""" +
                """"avatarUrl":"http://x/a.png","email":"s@example.com"}}}"""
        }
        val profile = repo.profile()
        assertEquals("Salma", profile.displayName)
        assertNull(profile.avatarUrl)
    }

    @Test
    fun `maps refusals to codes the UI can explain`() {
        val slow = CoreViewerRepository.mapError(AunException.RateLimited(4_000uL)) as ViewerRejected
        assertEquals(ViewerRejected.RATE_LIMITED, slow.code)
        assertEquals(4_000L, slow.retryAfterMs)
        val tooMany = AunException.Api(
            429u,
            ApiErrorBody(false, "", "raw", ApiErrorLanguage.EN, ApiErrorAction.RETRY, null, null, null, null, null)
        )
        assertEquals(ViewerRejected.RATE_LIMITED, (CoreViewerRepository.mapError(tooMany) as ViewerRejected).code)
        val disabled = CoreViewerRepository.mapError(AunException.Forbidden(null, "comments_disabled")) as ViewerRejected
        assertEquals(ViewerRejected.COMMENTS_DISABLED, disabled.code)
        val sentence = CoreViewerRepository.mapError(AunException.Forbidden(null, "You can't do that")) as ViewerRejected
        assertEquals(ViewerRejected.FORBIDDEN, sentence.code)
        assertEquals(
            "watch_later_full",
            (CoreViewerRepository.mapError(AunException.Conflict("watch_later_full", "full")) as ViewerRejected).code
        )
        assertTrue(CoreViewerRepository.mapError(AunException.Unauthorized(null, "x")) is CoreError.NotSignedIn)
        assertTrue(CoreViewerRepository.mapError(AunException.NotFound(null, "Video not found")) is CoreError.NotFound)
    }

    @Test
    fun `reads the channels the account manages, so their comments are its own`() = runTest {
        val repo = repository { call ->
            when (call.pathTemplate) {
                "/api/channels/access" -> """{"success":true,"data":[{"id":"ch-noor","name":"Noor"},{"id":"ch-huda","name":"Huda"}]}"""
                else -> """{"success":true,"result":{"invites":[]}}"""
            }
        }
        val nav = repo.creatorNavigation()
        assertTrue(nav.studio)
        assertEquals(setOf("ch-noor", "ch-huda"), nav.channelIds)
        val owner = ViewerOwnership("u-salma", nav.channelIds)
        assertTrue(owner.wrote("u-yusuf", "ch-noor"))
        assertTrue(owner.wrote("u-salma", null))
        assertFalse(owner.wrote("u-yusuf", null))
        assertFalse(owner.wrote("u-yusuf", "ch-other"))
        assertFalse(ViewerOwnership(null, nav.channelIds).wrote("u-yusuf", "ch-noor"))
    }
}
