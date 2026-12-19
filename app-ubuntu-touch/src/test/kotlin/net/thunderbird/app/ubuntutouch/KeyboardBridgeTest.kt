package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedPassword
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import org.junit.Test

class KeyboardBridgeTest : ComposeUiTestHarness() {
    @Test
    fun `a shared text field is shown the keyboard and takes its edits`() = runComposeTest {
        val keyboard = FakeKeyboard()
        var text by mutableStateOf("")
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) { TextFieldOutlined(text, { text = it }, label = "Name") }
            }
        }
        onNodeWithText("Name").performClick()
        waitForIdle()
        assertThat(keyboard.calls.last()).isEqualTo(true to false)

        keyboard.sent.emit(MaliitTextEdit.Commit("ab"))
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Preedit("c"))
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("cd"))
        waitForIdle()
        assertThat(text).isEqualTo("abcd")
        keyboard.sent.emit(MaliitTextEdit.Backspace)
        waitForIdle()
        assertThat(text).isEqualTo("abc")
    }

    @Test
    fun `edits go only to the focused field`() = runComposeTest {
        val keyboard = FakeKeyboard()
        var first by mutableStateOf("")
        var second by mutableStateOf("")
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) {
                    Column {
                        TextFieldOutlined(first, { first = it }, label = "First")
                        TextFieldOutlined(second, { second = it }, label = "Second")
                    }
                }
            }
        }
        onNodeWithText("First").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("one"))
        waitForIdle()
        onNodeWithText("Second").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("two"))
        waitForIdle()
        assertThat(first).isEqualTo("one")
        assertThat(second).isEqualTo("two")
    }

    @Test
    fun `a password field asks for hidden text`() = runComposeTest {
        val keyboard = FakeKeyboard()
        var text by mutableStateOf(TextFieldValue(""))
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) { TextFieldOutlinedPassword(text, { text = it }, label = "Secret") }
            }
        }
        onNodeWithText("Secret").performClick()
        waitForIdle()
        assertThat(keyboard.calls.last()).isEqualTo(true to true)
        keyboard.sent.emit(MaliitTextEdit.Commit("pw"))
        waitForIdle()
        assertThat(text.text).isEqualTo("pw")
    }

    @Test
    fun `enter in a single line field runs its action and closes the keyboard`() = runComposeTest {
        val keyboard = FakeKeyboard()
        var text by mutableStateOf("")
        var searched = 0
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) {
                    TextFieldOutlined(
                        text,
                        { text = it },
                        label = "Query",
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = ImeAction.Search,
                        ),
                        keyboardActions = KeyboardActions(onSearch = { searched++ }),
                    )
                }
            }
        }
        onNodeWithText("Query").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("x"))
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Enter)
        waitForIdle()
        assertThat(searched).isEqualTo(1)
        assertThat(text).isEqualTo("x")
        settle()
        waitForIdle()
        assertThat(keyboard.shown).isFalse()
    }

    @Test
    fun `enter in a multi line field adds a line break and keeps the keyboard`() = runComposeTest {
        val keyboard = FakeKeyboard()
        var text by mutableStateOf("")
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) {
                    TextFieldOutlined(text, { text = it }, label = "Body", isSingleLine = false)
                }
            }
        }
        onNodeWithText("Body").performClick()
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("a"))
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Enter)
        waitForIdle()
        keyboard.sent.emit(MaliitTextEdit.Commit("b"))
        waitForIdle()
        assertThat(text).isEqualTo("a\nb")
        settle()
        assertThat(keyboard.shown).isTrue()
    }

    @Test
    fun `moving focus between fields does not hide the keyboard but leaving all of them does`() = runComposeTest {
        val keyboard = FakeKeyboard()
        setContent {
            ThunderbirdBoltTheme {
                KeyboardBridge(keyboard) {
                    Column {
                        var a by remember { mutableStateOf("") }
                        var b by remember { mutableStateOf("") }
                        TextFieldOutlined(a, { a = it }, label = "A")
                        TextFieldOutlined(b, { b = it }, label = "B")
                        TextBodyLarge("Elsewhere")
                    }
                }
            }
        }
        onNodeWithText("A").performClick()
        waitForIdle()
        onNodeWithText("B").performClick()
        waitForIdle()
        settle()
        assertThat(keyboard.calls.none { !it.first }).isTrue()
        assertThat(keyboard.shown).isTrue()
    }

    @Test
    fun `without a keyboard the content is shown untouched`() = runComposeTest {
        var text by mutableStateOf("")
        setContent {
            ThunderbirdBoltTheme { KeyboardBridge(null) { TextFieldOutlined(text, { text = it }, label = "Plain") } }
        }
        onNodeWithText("Plain").performClick()
        waitForIdle()
        onNodeWithText("Plain").assertExists()
    }
}

/** Lets the bridge's short hide delay pass. */
private fun net.thunderbird.components.ui.testing.ComposeUiTestScope.settle() {
    repeat(5) {
        Thread.sleep(100)
        waitForIdle()
    }
}
