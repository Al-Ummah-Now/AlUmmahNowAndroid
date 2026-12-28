package net.alummahnow.feature.tags

import androidx.compose.runtime.mutableStateListOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.AunException
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class TagAssistTest {
    private val server = TagServer()
    private val about = TagContext("v1", mapOf("en" to "Tafsir"))

    private fun assist(vararg tags: String) =
        TagAssist(TagHelp(server, "c1"), mutableStateListOf(), mutableStateListOf(), tags.toList())

    private fun TagAssist.fromItem(input: TagInput = TagInput()) = groups(input, channelOnly = false).fromItem.map { it.tag }

    private fun TagAssist.own(input: TagInput = TagInput(), channelOnly: Boolean = false) = groups(input, channelOnly).own.map { it.tag }

    private fun TagAssist.offers(input: TagInput) = groups(input, channelOnly = false).offers.map { it.counterpart }

    @Test fun `the item is asked about every three seconds until it is done`() = runTest {
        server.found = listOf(TagServer.PENDING, TagServer.PENDING, TagServer.DONE)
        val assist = assist()
        launch { assist.readItem(about, listOf("a")) }
        runCurrent()
        assertEquals("the quick ones show at once", listOf("Tafsir", "تفسير", "Quran"), assist.fromItem())
        assertTrue(assist.isLooking)
        advanceTimeBy(2_999)
        assertEquals(1, server.calls.size)
        advanceUntilIdle()
        assertEquals(6_000, currentTime)
        assertEquals("the same request again", 1, server.calls.map { it.bodyJson }.distinct().size)
        assertEquals(3, server.calls.size)
        assertEquals(5, assist.fromItem().size)
        assertFalse(assist.isLooking)
    }

    private fun answer(status: String, vararg tags: String) =
        """{"status":"$status","suggestions":[${tags.joinToString(",") { """{"tag":"$it","language":"en","source":"title"}""" }}]}"""

    @Test fun `what is found later goes after what is there`() = runTest {
        server.found = listOf(answer("pending", "Tafsir", "Quran"), answer("done", "Revelation", "Quran", "Tafsir"))
        val assist = assist()
        assist.readItem(about, emptyList())
        assertEquals(listOf("Tafsir", "Quran", "Revelation"), assist.fromItem())
        server.found = listOf(answer("done", "Prayer"))
        assist.readItem(about.copy(title = mapOf("en" to "Prayer")), emptyList())
        assertEquals("another title starts again", listOf("Prayer"), assist.fromItem())
    }

    @Test fun `ten show at a time, and the next follow`() = runTest {
        server.found = listOf(answer("done", *(1..12).map { "tag $it" }.toTypedArray()))
        val assist = assist()
        assist.readItem(about, emptyList())
        assertEquals((1..10).map { "tag $it" }, assist.fromItem())
        assist.dismiss("tag 2")
        assertEquals(listOf("tag 1") + (3..11).map { "tag $it" }, assist.fromItem())
        assertEquals((3..12).map { "tag $it" }, assist.fromItem(TagInput(listOf("tag 1"))))
    }

    @Test fun `a tag found in the item stays there when it is the other language's too`() = runTest {
        server.found = listOf(answer("done", "صلاة"))
        val assist = assist()
        assist.readItem(about, emptyList())
        val added = TagInput(listOf("Prayer"))
        assist.readCounterparts(added.tags)
        assertEquals(listOf("صلاة"), assist.fromItem(added))
        assertTrue(assist.offers(added).isEmpty())
    }

    @Test fun `it stops quietly after a minute`() = runTest {
        server.found = listOf(TagServer.PENDING)
        val assist = assist()
        assist.readItem(about, emptyList())
        assertEquals(60_000, currentTime)
        assertEquals(20, server.calls.size)
        assertFalse(assist.isLooking)
        assertEquals("what was found stays", 3, assist.fromItem().size)
    }

    @Test fun `it stops when the screen closes`() = runTest {
        server.found = listOf(TagServer.PENDING)
        val assist = assist()
        val open = launch { assist.readItem(about, emptyList()) }
        advanceTimeBy(3_001)
        open.cancel()
        advanceUntilIdle()
        assertEquals(2, server.calls.size)
        assertFalse(assist.isLooking)
    }

    @Test fun `a server without the endpoints is asked once, and nothing shows`() = runTest {
        server.failure = AunException.NotFound(null, "")
        val assist = assist()
        repeat(2) {
            assist.readItem(about, emptyList())
            assist.readOwn("")
            assist.readCounterparts(listOf("Prayer"))
        }
        assertEquals(3, server.calls.size)
        assertEquals(TagGroups(), assist.groups(TagInput(listOf("Prayer")), channelOnly = false))
        assertFalse(assist.isLooking)
    }

    @Test fun `after another failure it is asked again the next time`() = runTest {
        server.failure = AunException.Network("")
        val assist = assist()
        assist.readOwn("")
        assertTrue(assist.own().isEmpty())
        server.failure = null
        assist.readOwn("")
        assertEquals(3, assist.own().size)
    }

    @Test fun `without a title, a description or a video nothing is asked`() = runTest {
        val assist = assist()
        assist.readItem(TagContext(), emptyList())
        assist.readItem(null, emptyList())
        assertTrue(server.calls.isEmpty())
    }

    @Test fun `what is on the item, dismissed or shown already is not offered`() = runTest {
        server.found = listOf("""{"status":"done","suggestions":[{"tag":"FIQH","source":"title"},{"tag":"Tafsir","source":"title"}]}""")
        val assist = assist()
        assist.readItem(about, emptyList())
        assist.readOwn("")
        assertEquals(listOf("FIQH", "Tafsir"), assist.fromItem())
        assertEquals("fiqh is in the group above", listOf("رمضان", "Friday sermon"), assist.own())
        assist.dismiss("Friday sermon")
        assertEquals(emptyList<String>(), assist.own(TagInput(listOf("رَمضان"))))
        assertTrue(assist.fromItem(TagInput(listOf("fiqh", "tafsir"))).isEmpty())
        assertEquals("at the limit nothing can be added", TagGroups(), assist.groups(TagInput((1..30).map { "t$it" }), channelOnly = false))
    }

    @Test fun `typing narrows the suggestions before the server has answered`() = runTest {
        val assist = assist()
        assist.readItem(about, emptyList())
        assist.readOwn("")
        assertEquals(listOf("Friday sermon"), assist.own(TagInput(text = "fri")))
        assertEquals(listOf("Tafsir"), assist.fromItem(TagInput(text = "TAF")))
    }

    @Test fun `the glossary is offered while typing, and never for tags to remove`() = runTest {
        val assist = assist()
        assist.readOwn("")
        assertEquals("the channel's own, before anything is typed", listOf("fiqh", "رمضان", "Friday sermon"), assist.own())
        assist.readOwn("r")
        val typing = TagInput(text = "r")
        assertEquals(listOf("Friday sermon", "Prayer"), assist.own(typing))
        assertEquals(listOf("Friday sermon"), assist.own(typing, channelOnly = true))
    }

    @Test fun `only tags added here are offered in the other language`() = runTest {
        val assist = assist("fiqh")
        assist.readCounterparts(listOf("fiqh"))
        assertTrue(server.calls.isEmpty())
        val added = TagInput(listOf("fiqh", "Prayer", "Al-Andalus", "Fasting"))
        assist.readCounterparts(added.tags)
        assertEquals("""{"tags":["Prayer","Al-Andalus","Fasting"]}""", server.calls.single().bodyJson)
        assertEquals(listOf("صلاة", "صيام"), assist.offers(added))
        assertEquals("gone with its tag", listOf("صيام"), assist.offers(added.without("Prayer")))
        assist.dismiss("صيام")
        assertEquals(listOf("صلاة"), assist.offers(added))
    }

    @Test fun `a counterpart that was added is not asked back`() = runTest {
        val assist = assist()
        assist.readCounterparts(listOf("Prayer"))
        val both = TagInput(listOf("Prayer", "صلاة"))
        assist.readCounterparts(both.tags)
        assertEquals(1, server.calls.size)
        assertTrue(assist.offers(both).isEmpty())
    }

    @Test fun `tags added one after the other are asked for together`() = runTest {
        val assist = assist()
        val first = launch { assist.readCounterparts(listOf("Prayer")) }
        advanceTimeBy(100)
        first.cancel()
        assist.readCounterparts(listOf("Prayer", "Fasting"))
        assertEquals("""{"tags":["Prayer","Fasting"]}""", server.calls.single().bodyJson)
    }
}
