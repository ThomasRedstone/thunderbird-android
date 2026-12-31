package net.thunderbird.feature.mail.message.reader.impl.ui.molecule

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.containsExactly
import kotlin.test.Test
import kotlinx.collections.immutable.persistentSetOf
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.feature.mail.message.reader.api.domain.MessageReaderAction

class DefaultMessageReaderBottomSheetTest : ComposeUiTestHarness() {
    @Test
    fun `each action row is a button labelled with its action`() = runComposeTest {
        val clicked = mutableListOf<MessageReaderAction>()
        setContent {
            ThunderbirdBoltTheme {
                MessageReaderBottomSheetContent(
                    actions = persistentSetOf(
                        MessageReaderAction.Reply,
                        MessageReaderAction.Forward,
                        MessageReaderAction.Next,
                    ),
                    onClick = { clicked += it },
                )
            }
        }

        listOf("Reply", "Forward", "Next message").forEach { label ->
            onNodeWithText(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        }
        onNodeWithText("Forward").performClick()

        assertThat(clicked).containsExactly(MessageReaderAction.Forward)
    }
}
