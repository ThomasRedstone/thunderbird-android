package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.prop
import assertk.assertions.single
import assertk.assertions.startsWith
import java.nio.file.Files
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalTestApi::class)
class SemanticsDumpTest {
    @get:Rule
    val directory = TemporaryFolder()

    private val testMode = TestMode(setOf("127.0.0.1"))

    @Test
    fun `without test mode there is no hook, even with the variable set and a request waiting`() {
        val dump = directory.root.toPath().resolve("semantics.tsv")
        Files.writeString(dump.resolveSibling("semantics.tsv.request"), "token-1")
        val before = directory.root.list()!!.sorted()

        val files = semanticsDumpFromEnvironment(null, mapOf(TEST_SEMANTICS_VARIABLE to dump.toString()))

        // Main composes the hook only for non-null files: nothing polls, nothing is written.
        assertThat(files).isNull()
        assertThat(directory.root.list()!!.sorted()).isEqualTo(before)
        assertThat(Files.exists(dump)).isFalse()
    }

    @Test
    fun `the hook is only on in test mode with a file`() {
        val path = directory.root.toPath().resolve("semantics.tsv")
        assertThat(semanticsDumpFromEnvironment(testMode, emptyMap())).isNull()
        assertThat(semanticsDumpFromEnvironment(testMode, mapOf(TEST_SEMANTICS_VARIABLE to " "))).isNull()
        val files = semanticsDumpFromEnvironment(testMode, mapOf(TEST_SEMANTICS_VARIABLE to path.toString()))
        assertThat(files).isNotNull().all {
            prop(SemanticsDumpFiles::dump).isEqualTo(path)
            prop(SemanticsDumpFiles::request).isEqualTo(path.resolveSibling("semantics.tsv.request"))
        }
        // Choosing the files writes nothing; only a request does.
        assertThat(directory.root.list()!!.toList()).isEqualTo(emptyList<String>())
    }

    @Test
    fun `controls are listed with role, window bounds, state and label`() = runComposeUiTest {
        val focus = FocusRequester()
        setContent {
            Screen {
                ButtonText("Move message", {}, Modifier.focusRequester(focus))
                ButtonText("Save message", {}, enabled = false)
                TextBodyLarge("Saved operations")
            }
        }
        runOnIdle { focus.requestFocus() }
        waitForIdle()

        val frame = SemanticsDumpFrame(392, 851, screenX = 10, screenY = 40, contentX = 0, contentY = 5)
        val entries = semanticsEntries(onAllNodes(isRoot()).fetchSemanticsNodes(), frame)

        val move = entries.single { it.label == "Move message" }
        assertThat(move.role).isEqualTo("Button")
        assertThat(move.actions).isEqualTo(listOf("click"))
        assertThat(move.enabled).isTrue()
        assertThat(move.focused).isTrue()
        assertThat(move.layer).isEqualTo(0)
        assertThat(move.pane).isEqualTo("window")
        val node = onNodeWithText("Move message").fetchSemanticsNode()
        assertThat(move.top).isEqualTo(node.boundsInWindow.top.toInt() + 5)
        assertThat(move.left).isEqualTo(node.boundsInWindow.left.toInt())

        val save = entries.single { it.label == "Save message" }
        assertThat(save.enabled).isFalse()
        assertThat(save.focused).isFalse()

        // plain text is not a control: listed with its place, but only its length
        val heading = entries.single { it.label == "<text 16 chars>" }
        assertThat(heading.role).isEqualTo("-")
        assertThat(heading.actions).isEqualTo(emptyList<String>())

        val text = semanticsDumpText("t-7", frame, onAllNodes(isRoot()).fetchSemanticsNodes())
        assertThat(text.lines().first()).isEqualTo("mail-semantics\t2\ttoken=t-7\twindow=392x851\tscreen=10,40")
        assertThat(text.lines().single { it.endsWith("\tMove message\t-") })
            .isEqualTo(
                "0\twindow\tButton\t${move.left}\t${move.top}\t${move.right}\t${move.bottom}" +
                    "\t1\t1\tclick\tMove message\t-",
            )
        assertThat(text).contains("\t0\t0\tclick\tSave message\t-\n")
    }

    @Test
    fun `only control labels reach the dump, never a value, message text or an address`() = runComposeUiTest {
        setContent {
            Screen {
                TextFieldOutlined("someone@example.test typed text", {}, label = "Email address")
                ButtonText("Reply to test@greenmail.test", {})
                TextBodyLarge("Body of message 5.")
                Row(Modifier.clickable {}) { TextBodyLarge("Alice Test 5") }
                ButtonText("A button whose label goes on well past anything a button or a field label would say", {})
            }
        }
        waitForIdle()

        val text = semanticsDumpText("t", SemanticsDumpFrame(392, 851), onAllNodes(isRoot()).fetchSemanticsNodes())
        val entries = semanticsEntries(onAllNodes(isRoot()).fetchSemanticsNodes())

        assertThat(text).all {
            doesNotContain("someone")
            doesNotContain("typed text")
            doesNotContain("greenmail")
            doesNotContain("Body of")
            doesNotContain("Alice")
            contains("\tReply to <address>\t-\n")
            contains("\t<text 18 chars>\t-\n")
            contains("\tclick\t<text 12 chars>\t-\n")
            contains("\tButton\t")
            contains("\t<text 83 chars>\t-\n")
        }
        assertThat(entries.filter { "edit" in it.actions }).single().all {
            prop(SemanticsEntry::label).isEqualTo("Email address")
            prop(SemanticsEntry::role).isEqualTo("TextField")
        }
    }

    @Test
    fun `a field's selection is written as empty, all or part, never as its text or length`() = runComposeUiTest {
        setContent {
            Screen {
                TextFieldOutlined("", {}, label = "Server")
                TextFieldOutlined("rt-secret", {}, label = "Password")
            }
        }
        waitForIdle()
        fun selectionOf(label: String) =
            semanticsEntries(onAllNodes(isRoot()).fetchSemanticsNodes()).single { it.label == label }.selection

        onNodeWithText("Password").performTextInputSelection(TextRange(9))
        waitForIdle()
        val caret = selectionOf("Password")
        onNodeWithText("Password").performTextInputSelection(TextRange(2, 9))
        waitForIdle()
        val part = selectionOf("Password")
        onNodeWithText("Password").performTextInputSelection(TextRange(0, 9))
        waitForIdle()
        val all = selectionOf("Password")
        val text = semanticsDumpText("t", SemanticsDumpFrame(392, 851), onAllNodes(isRoot()).fetchSemanticsNodes())

        assertThat(selectionOf("Server")).isEqualTo("empty")
        assertThat(caret).isEqualTo("part")
        assertThat(part).isEqualTo("part")
        assertThat(all).isEqualTo("all")
        assertThat(text).all {
            contains("\tclick,edit\tPassword\tall\n")
            contains("\tclick,edit\tServer\tempty\n")
            doesNotContain("secret")
        }
    }

    @Test
    fun `a control scrolled out of view has an empty box`() = runComposeUiTest {
        setContent {
            Screen {
                Row(Modifier.width(200.dp).horizontalScroll(rememberScrollState())) {
                    ButtonText("View source", {}, Modifier.width(180.dp))
                    ButtonText("Save message", {}, Modifier.width(180.dp))
                    ButtonText("Move message", {}, Modifier.width(180.dp))
                }
            }
        }
        waitForIdle()

        val entries = semanticsEntries(onAllNodes(isRoot()).fetchSemanticsNodes())

        val source = entries.single { it.label == "View source" }
        assertThat(source.right > source.left).isTrue()
        val move = entries.single { it.label == "Move message" }
        assertThat(move.right).isEqualTo(move.left)
    }

    @Test
    fun `a dialog is its own layer, marked dialog`() = runComposeUiTest {
        setContent {
            Screen {
                ButtonText("Account name", {})
                Dialog(onDismissRequest = {}) {
                    ThunderbirdBoltTheme { ButtonText("Accept", {}) }
                }
            }
        }
        waitForIdle()

        val entries = semanticsEntries(onAllNodes(isRoot()).fetchSemanticsNodes())

        assertThat(entries.single { it.label == "Account name" }.layer).isEqualTo(0)
        assertThat(entries.single { it.label == "Accept" }).all {
            prop(SemanticsEntry::layer).isEqualTo(1)
            prop(SemanticsEntry::pane).isEqualTo("dialog")
        }
    }

    @Test
    fun `a request is answered once per token, by an atomic write`() = runComposeUiTest {
        val dump = directory.root.toPath().resolve("semantics.tsv")
        val files = SemanticsDumpFiles(dump)
        setContent {
            SemanticsDumpEffect(files, { SemanticsDumpFrame(392, 851) }, { onAllNodes(isRoot()).fetchSemanticsNodes() })
            Screen { ButtonText("Move message", {}) }
        }
        waitForIdle()
        assertThat(Files.exists(dump)).isFalse()

        Files.writeString(files.request, "first\n")
        waitUntil(timeoutMillis = 10_000) { Files.exists(dump) }
        assertThat(Files.readString(dump)).all {
            startsWith("mail-semantics\t2\ttoken=first\t")
            contains("\tMove message\t-\n")
        }
        Files.delete(dump)
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        assertThat(Files.exists(dump)).isFalse()

        Files.writeString(files.request, "second")
        waitUntil(timeoutMillis = 10_000) { Files.exists(dump) }
        assertThat(Files.readString(dump)).startsWith("mail-semantics\t2\ttoken=second\t")
        assertThat(directory.root.list()!!.sorted()).isEqualTo(listOf("semantics.tsv", "semantics.tsv.request"))
    }

    @Composable
    private fun Screen(content: @Composable () -> Unit) {
        ThunderbirdBoltTheme { Column(Modifier.size(392.dp, 851.dp)) { content() } }
    }
}
