package net.thunderbird.feature.mail.message.list.ui.component

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontWeight
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEqualTo
import assertk.assertions.isTrue
import kotlin.test.Test
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.preferences.MessageListItemStyle
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.component.atom.MESSAGE_ITEM_FAVOURITE_ICON_BUTTON_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_ATTACHMENT_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.ClassicMessageItem
import net.thunderbird.feature.mail.message.list.ui.component.organism.ClassicMessageItemColors
import net.thunderbird.feature.mail.message.list.ui.component.organism.ClassicMessageItemDefaults
import net.thunderbird.feature.mail.message.list.ui.component.organism.classicPreviewText
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.Avatar
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

class ClassicMessageItemTest : ComposeUiTestHarness() {
    @Test
    fun `default preferences keep the new design row`() {
        assertThat(
            MessageListPreferences(
                density = UiDensity.Default,
                groupConversations = false,
                showCorrespondentNames = true,
                showMessageAvatar = true,
                showFavouriteButton = true,
                senderAboveSubject = false,
                excerptLines = 1,
                dateTimeFormat = MessageListDateTimeFormat.Contextual,
            ).itemStyle,
        ).isEqualTo(MessageListItemStyle.Default)
    }

    @Test
    fun `row shows subject and date, and the sender leads the preview like the released app`() = runComposeTest {
        setRow(message(MessageItemUi.State.Unread))

        onNodeWithText("Controlled subject").assertExists()
        onNodeWithText("12:34").assertExists()
        onNodeWithText("Controlled sender – Controlled preview").assertExists()
    }

    @Test
    fun `sender above subject swaps the subject into the preview line`() = runComposeTest {
        setRow(message(MessageItemUi.State.Read), preferences().copy(senderAboveSubject = true))

        onNodeWithText("Controlled sender").assertExists()
        onNodeWithText("Controlled subject – Controlled preview").assertExists()
    }

    @Test
    fun `no preview lines drops the excerpt and its separator`() = runComposeTest {
        setRow(message(MessageItemUi.State.Read), preferences().copy(excerptLines = 0))

        onNodeWithText("Controlled sender").assertExists()
        onNodeWithText("Controlled preview", substring = true).assertDoesNotExist()
    }

    @Test
    fun `preview text bolds the leading part only when unread`() {
        val unread = classicPreviewText("Sender", "Preview", unread = true, previewColor = Color.Red)
        assertThat(unread.text).isEqualTo("Sender – Preview")
        assertThat(unread.spanStyles.map { it.item.fontWeight to it.start }).containsExactly(
            FontWeight.Bold to 0,
            null to 6,
        )
        assertThat(unread.spanStyles[1].item.color).isEqualTo(Color.Red)

        val read = classicPreviewText("Sender", "", unread = false, previewColor = Color.Red)
        assertThat(read.text).isEqualTo("Sender")
        assertThat(read.spanStyles.single().item.fontWeight).isEqualTo(FontWeight.Normal)
    }

    @Test
    fun `read rows dim their text to the outline colour and unread rows use on surface`() = runComposeTest {
        var read: ClassicMessageItemColors? = null
        var unread: ClassicMessageItemColors? = null
        var outline = Color.Unspecified
        var onSurface = Color.Unspecified
        var surface = Color.Unspecified
        setContent {
            ThunderbirdBoltTheme {
                read = ClassicMessageItemDefaults.colors(read = true, selected = false, active = false, false)
                unread = ClassicMessageItemDefaults.colors(read = false, selected = false, active = false, false)
                outline = BoltTheme.colors.outline
                onSurface = BoltTheme.colors.onSurface
                surface = BoltTheme.colors.surface
            }
        }
        waitForIdle()

        assertThat(read!!.foreground).isEqualTo(outline)
        assertThat(unread!!.foreground).isEqualTo(onSurface)
        assertThat(read!!.background).isEqualTo(surface)
        assertThat(unread!!.background).isEqualTo(surface)
        assertThat(outline).isNotEqualTo(onSurface)
    }

    @Test
    fun `density uses the released paddings`() {
        assertThat(ClassicMessageItemDefaults.spacing(UiDensity.Compact).verticalPadding.value).isEqualTo(4f)
        assertThat(ClassicMessageItemDefaults.spacing(UiDensity.Default).verticalPadding.value).isEqualTo(12f)
        assertThat(ClassicMessageItemDefaults.spacing(UiDensity.Relaxed).verticalPadding.value).isEqualTo(16f)
    }

    @Test
    fun `attachment clip shows only for messages with attachments`() = runComposeTest {
        val state = mutableStateOf(message(MessageItemUi.State.Read))
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(state.value, preferences(), null, {}, {}, {}, {})
            }
        }
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_ATTACHMENT_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()

        state.value = state.value.copy(hasAttachments = true)
        waitForIdle()
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_ATTACHMENT_TEST_TAG, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `avatar shows the monogram and is hidden when contact pictures are off`() = runComposeTest {
        val preferences = mutableStateOf(preferences())
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(message(MessageItemUi.State.Read), preferences.value, null, {}, {}, {}, {})
            }
        }
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG, useUnmergedTree = true).assertExists()
        onNodeWithText("C", useUnmergedTree = true).assertExists()

        preferences.value = preferences.value.copy(showMessageAvatar = false)
        waitForIdle()
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `row dispatches open, select, avatar and favourite`() = runComposeTest {
        var opened = 0
        var avatarClicks = 0
        val state = mutableStateOf(message(MessageItemUi.State.Unread))
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(
                    state = state.value,
                    preferences = preferences(),
                    accountIndicator = null,
                    onClick = { opened++ },
                    onLongClick = { state.value = state.value.copy(selected = true) },
                    onAvatarClick = { avatarClicks++ },
                    onFavouriteChange = { state.value = state.value.copy(starred = it) },
                    modifier = Modifier.testTag("classic-row"),
                )
            }
        }
        onNodeWithTag("classic-row").performClick()
        assertThat(opened).isEqualTo(1)
        onNodeWithTag(CLASSIC_MESSAGE_ITEM_AVATAR_TEST_TAG, useUnmergedTree = true).performClick()
        assertThat(avatarClicks).isEqualTo(1)
        onNodeWithTag(MESSAGE_ITEM_FAVOURITE_ICON_BUTTON_TEST_TAG).performClick()
        assertThat(state.value.starred).isTrue()
        onNodeWithTag(MESSAGE_ITEM_FAVOURITE_ICON_BUTTON_TEST_TAG).performClick()
        assertThat(state.value.starred).isFalse()
        onNodeWithTag("classic-row").performTouchInput { longClick() }
        assertThat(state.value.selected).isTrue()
        assertThat(opened).isEqualTo(1)
    }

    @Test
    fun `hidden favourite button leaves no star`() = runComposeTest {
        setRow(message(MessageItemUi.State.Read), preferences().copy(showFavouriteButton = false))

        onNodeWithTag(MESSAGE_ITEM_FAVOURITE_ICON_BUTTON_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun `a two-line row is as tall as the released row, each line at its full height`() = runComposeTest {
        val twoLines = "Body of the message, long enough to wrap onto the second preview line of the row ".repeat(4)
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(
                    message(MessageItemUi.State.Read).copy(excerpt = twoLines),
                    preferences().copy(excerptLines = 2),
                    null, {}, {}, {}, {},
                    Modifier.testTag("classic-row"),
                )
            }
        }

        // 12 dp padding, the 24 sp subject line, 2 dp margin, two 22 sp preview lines (20 sp x 1.1), 12 dp padding:
        // message_list_item.xml at the default density, 94 dp as the Android reference measures
        assertThat(onNodeWithTag("classic-row").fetchSemanticsNode().boundsInRoot.height).isEqualTo(94f)
        val preview = onNodeWithTag(CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertThat(preview.boundsInRoot.top).isEqualTo(38f)
    }

    private fun ComposeUiTestScope.setRow(state: MessageItemUi, preferences: MessageListPreferences = preferences()) {
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(state, preferences, null, {}, {}, {}, {})
            }
        }
    }

    private fun message(state: MessageItemUi.State) = MessageItemUi(
        state = state,
        id = "fixture-1",
        messageReference = "controlled-reference",
        account = Account(AccountIdFactory.create(), Color.Blue),
        senders = ComposedAddressUi("Controlled sender", avatar = Avatar.Monogram("C"), color = Color(0xFF1E88E5)),
        subject = "Controlled subject",
        excerpt = "Controlled preview",
        formattedReceivedAt = "12:34",
        hasAttachments = false,
        starred = false,
        encrypted = false,
        answered = false,
        forwarded = false,
        selected = false,
    )

    private fun preferences() = MessageListPreferences(
        density = UiDensity.Default,
        groupConversations = false,
        showCorrespondentNames = true,
        showMessageAvatar = true,
        showFavouriteButton = true,
        senderAboveSubject = false,
        excerptLines = 1,
        dateTimeFormat = MessageListDateTimeFormat.Contextual,
        itemStyle = MessageListItemStyle.Classic,
    )
}
