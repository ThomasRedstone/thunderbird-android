package net.thunderbird.feature.mail.message.list.internal.ui

import androidx.compose.ui.test.assertIsDisplayed
import kotlin.test.Test
import net.thunderbird.feature.mail.message.list.internal.ui.component.MessageListItemDefaults
import net.thunderbird.feature.mail.message.list.preferences.MessageListItemStyle
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_PREVIEW_SEPARATOR
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

/**
 * Every [MessageListScreenRendererJvmTest] test again with [MessageListItemStyle.Classic], plus the classic row's own
 * wiring: the list picks it only when asked, and the row keeps the root test tags hosts look rows up by.
 */
class ClassicMessageListScreenRendererJvmTest : MessageListScreenRendererJvmTest() {
    override val itemStyle = MessageListItemStyle.Classic
    override val senderAboveSubject = false

    @Test
    fun `classic style draws the classic row with the sender leading the preview`() = runComposeTest {
        val message = sampleMessages().first()
        setContent(state(listOf(message)), mutableListOf())

        onNodeWithTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText(
            "${message.senders.displayName}$CLASSIC_MESSAGE_ITEM_PREVIEW_SEPARATOR${message.excerpt}",
        ).assertIsDisplayed()
    }

    @Test
    fun `default style keeps the new design row`() = runComposeTest {
        val message = sampleMessages().first()
        val state = state(listOf(message))
        setContent(
            state.copy(preferences = state.preferences.copy(itemStyle = MessageListItemStyle.Default)),
            mutableListOf(),
        )

        onNodeWithText(message.subject).assertIsDisplayed()
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `classic rows keep the root test tag of their state`() = runComposeTest {
        val read = sampleMessages().first()
        setContent(state(listOf(read)), mutableListOf())
        onNodeWithTag(MessageListItemDefaults.READ_MESSAGE_LIST_TEST_TAG, useUnmergedTree = true).assertExists()

        setContent(state(listOf(read.copy(state = MessageItemUi.State.Unread))), mutableListOf())
        onNodeWithTag(MessageListItemDefaults.UNREAD_MESSAGE_LIST_TEST_TAG, useUnmergedTree = true).assertExists()

        setContent(state(listOf(read.copy(state = MessageItemUi.State.New))), mutableListOf())
        onNodeWithTag(MessageListItemDefaults.NEW_MESSAGE_LIST_TEST_TAG, useUnmergedTree = true).assertExists()
    }
}
