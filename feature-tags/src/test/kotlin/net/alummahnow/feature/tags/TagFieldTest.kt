package net.alummahnow.feature.tags

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import net.alummahnow.core.AunException
import net.alummahnow.core.bridge.studio.TagContext
import net.alummahnow.core.bridge.studio.TagInput
import net.alummahnow.core.bridge.studio.TagServer
import net.alummahnow.design.format.isolate
import net.alummahnow.design.theme.AunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
// Texts have their real widths
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class TagFieldTest {
    @get:Rule val compose = createComposeRule()

    private val server = TagServer()
    private var input = TagInput()
    private val long = "x".repeat(60)

    @Before fun language() = RuntimeEnvironment.setQualifiers("en-ldltr")

    @Composable
    private fun Form(start: TagInput, about: TagContext?, isStream: Boolean) = AunTheme {
        var box by rememberSaveable(stateSaver = TagInputSaver) { mutableStateOf(start) }
        input = box
        WithTagHelp(server, "c1") {
            Column(Modifier.width(360.dp)) {
                TagField(box, { box = it(box) }, "Tags", "tags", about = about, isStream = isStream)
                Button({}) { }
            }
        }
    }

    private fun show(start: TagInput = TagInput(), about: TagContext? = null, isStream: Boolean = false) =
        compose.setContent { Form(start, about, isStream) }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

    private fun gone(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).assertCountEquals(0)

    @Test fun `Enter, the keyboard's button and a comma add what is typed`() {
        show()
        node("tags").performTextInput("fiqh")
        node("tags").performKeyInput { pressKey(Key.Enter) }
        node("tags").performTextInput("Friday sermon")
        node("tags").performImeAction()
        node("tags").performTextInput("salah,")
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh", "Friday sermon", "salah")), input) }
    }

    /** The first letter's place in the text's own line. */
    private fun firstLetter(): Rect {
        val layouts = mutableListOf<TextLayoutResult>()
        node("tags").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().getBoundingBox(0)
    }

    @Test fun `typed text starts beside the last chip, whatever language is typed`() {
        show(TagInput(listOf("fiqh")))
        val lone = node("tags").fetchSemanticsNode().size.height
        node("tags").performTextInput("ab")
        assertEquals(0f, firstLetter().left, 1f)
        assertEquals("on the chip's own line", lone, node("tags").fetchSemanticsNode().size.height)
        node("tags").performTextReplacement("صلا")
        val word = firstLetter()
        assertTrue("an Arabic word is beside the chip too: ${word.right}", word.right < with(compose.density) { 60.dp.toPx() })
        node("tags").performTextReplacement("a tag that is longer than what is left of the line")
        compose.waitForIdle()
        assertTrue("on a line of its own", node("tags").fetchSemanticsNode().size.height > lone)
    }

    @Test fun `leaving the box adds what is typed`() {
        show()
        node("tags").performTextInput("fiqh")
        compose.runOnIdle { assertTrue(input.tags.isEmpty()) }
        compose.onNodeWithTag("tags").performKeyInput { pressKey(Key.Tab) }
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh")), input) }
    }

    @Test fun `backspace in the empty box takes the last tag, in a word only a letter`() {
        show(TagInput(listOf("fiqh", "salah")))
        node("tags").performTextInput("ab")
        node("tags").performKeyInput { pressKey(Key.Backspace) }
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh", "salah"), "a"), input) }
        node("tags").performKeyInput {
            pressKey(Key.Backspace)
            pressKey(Key.Backspace)
        }
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh")), input) }
    }

    @Test fun `a tag that is too long stays in the box and says so`() {
        show()
        node("tags").performTextReplacement("fiqh, $long, salah")
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh", "salah"), "$long,"), input) }
        node("tags-too-long").assertTextEquals("This tag is too long. A tag can have up to 50 characters.").assertIsDisplayed()
        node("tags").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        node("tags").performTextReplacement("short")
        gone("tags-too-long")
    }

    @Test fun `typing goes on after a refused tag's comma`() {
        show(TagInput(text = long))
        node("tags").performTextInputSelection(TextRange(long.length))
        node("tags").performTextInput("،")
        node("tags").performTextInput("fiqh")
        compose.runOnIdle { assertEquals("$long،fiqh", input.text) }
        node("tags").performTextInput("،")
        compose.runOnIdle { assertEquals(TagInput(listOf("fiqh"), "$long،"), input) }
        node("tags").performTextInput("salah")
        compose.runOnIdle { assertEquals("$long،salah", input.text) }
    }

    @Test fun `tags over the limit stay in the box and say so`() {
        show(TagInput((1..29).map { "t$it" }))
        node("tags").performTextReplacement("a, b, c")
        compose.runOnIdle { assertEquals("b, c", input.text) }
        node("tags-too-many").assertTextEquals("You can add up to 30 tags. The others are still in the box.")
    }

    @Test fun `a chip is removed by its button, which names the tag`() {
        show(TagInput(listOf("fiqh", "صلاة")))
        node("tag-remove-fiqh").assertContentDescriptionEquals("Remove tag ${isolate("fiqh")}").performClick()
        compose.runOnIdle { assertEquals(listOf("صلاة"), input.tags) }
    }

    @Test fun `long press shows the whole tag, and a screen reader reads it whole`() {
        val tag = "The fiqh of prayer for travellers and the sick now"
        show(TagInput(listOf(tag)))
        compose.onNodeWithText(tag).performTouchInput { longClick() }
        compose.onAllNodesWithText(tag).assertCountEquals(2)
        // The text field, and with it its menu, has no part in it
        node("tags").assertIsNotFocused()
    }

    @Test fun `the item's suggestions say where they came from`() {
        show(about = TagContext("v1"))
        node("tags-item").assertIsDisplayed()
        compose.onNodeWithText("From this video").assertIsDisplayed()
        node("tag-add-Tafsir").assertContentDescriptionEquals("Add tag ${isolate("Tafsir")}. From the title")
        node("tag-add-Quran").assertContentDescriptionEquals("Add tag ${isolate("Quran")}. From the description")
        node("tag-add-أسباب النزول").assertContentDescriptionEquals("Add tag ${isolate("أسباب النزول")}. From the transcript")
        node("tag-add-Reasons for revelation")
            .assertContentDescriptionEquals("Add tag ${isolate("Reasons for revelation")}. From the translation")
        node("tag-add-fiqh").assertContentDescriptionEquals("Add tag ${isolate("fiqh")}. Used on your channel")
        node("tags-item-all").performClick()
        compose.runOnIdle { assertEquals(listOf("Tafsir", "تفسير", "Quran", "أسباب النزول", "Reasons for revelation"), input.tags) }
        gone("tags-item")
    }

    @Test fun `while more is looked for the box goes on working`() {
        server.found = listOf(TagServer.PENDING, TagServer.DONE)
        show(about = TagContext("v1"), isStream = true)
        compose.onNodeWithText("From the title and description").assertIsDisplayed()
        node("tags-looking").assertIsDisplayed()
        node("tag-add-Quran").performClick()
        compose.runOnIdle { assertEquals(listOf("Quran"), input.tags) }
        compose.mainClock.advanceTimeBy(3_100)
        compose.waitForIdle()
        gone("tags-looking")
        node("tag-add-أسباب النزول").assertIsDisplayed()
    }

    @Test fun `a suggestion completes the word, and a dismissed one stays away`() {
        show()
        node("tag-dismiss-fiqh").performClick()
        gone("tag-add-fiqh")
        node("tags").performTextInput("fri")
        node("tag-add-Friday sermon").performClick()
        compose.runOnIdle { assertEquals(TagInput(listOf("Friday sermon")), input) }
        gone("tag-add-fiqh")
        node("tag-add-رمضان").assertIsDisplayed()
    }

    @Test fun `the other language is offered and never added by itself`() {
        show()
        node("tags").performTextInput("Prayer,")
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle { assertEquals(listOf("Prayer"), input.tags) }
        node("tag-add-صلاة").assertContentDescriptionEquals("Add tag ${isolate("صلاة")}. Arabic").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle { assertEquals(listOf("Prayer", "صلاة"), input.tags) }
        gone("tags-offers")
    }

    @Test fun `several at once have one button for all`() {
        show()
        node("tags").performTextReplacement("#Prayer #Fasting")
        node("tags").performImeAction()
        compose.mainClock.advanceTimeBy(300)
        node("tags-offers-all").performClick()
        compose.runOnIdle { assertEquals(listOf("Prayer", "Fasting", "صلاة", "صيام"), input.tags) }
    }

    @Test fun `without the endpoints the box works the same`() {
        server.failure = AunException.NotFound(null, "")
        show(about = TagContext("v1"))
        gone("tags-item")
        gone("tags-own")
        node("tags").performTextInput("fiqh,")
        compose.runOnIdle { assertEquals(listOf("fiqh"), input.tags) }
        gone("tags-offers")
    }

    @Test fun `a rotation keeps the text, the tags and what was dismissed`() {
        val rotation = StateRestorationTester(compose)
        rotation.setContent { Form(TagInput(), TagContext("v1"), isStream = false) }
        node("tags").performTextReplacement("Prayer,")
        node("tags").performTextInput("half a wo")
        compose.mainClock.advanceTimeBy(300)
        node("tag-dismiss-صلاة").performClick()
        rotation.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle { assertEquals(TagInput(listOf("Prayer"), "half a wo"), input) }
        gone("tag-add-صلاة")
    }
}
