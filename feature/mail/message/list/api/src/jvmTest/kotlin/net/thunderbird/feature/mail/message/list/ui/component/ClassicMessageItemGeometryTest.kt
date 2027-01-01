package net.thunderbird.feature.mail.message.list.ui.component

import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import kotlin.test.Test
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.preferences.MessageListItemStyle
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_FIRST_LINE_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG
import net.thunderbird.feature.mail.message.list.ui.component.organism.ClassicMessageItem
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.Avatar
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi

/**
 * The classic row's height on the desktop, where the text is laid out with real font metrics (the Android host test
 * lays text out with stand-in metrics, so heights there say nothing about the row).
 */
class ClassicMessageItemGeometryTest : ComposeUiTestHarness() {
    @Test
    fun `a two-line row is as tall as the released row, each line at its full height`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(
                    state = message(),
                    preferences = preferences(),
                    accountIndicator = null,
                    onClick = {},
                    onLongClick = {},
                    onAvatarClick = {},
                    onFavouriteChange = {},
                    modifier = Modifier.testTag(ROW_TAG),
                )
            }
        }

        // 12 dp padding, the 24 sp subject line, 2 dp margin, two 22 sp preview lines (20 sp x 1.1), 12 dp padding:
        // message_list_item.xml at the default density, 94 dp as the Android reference measures
        assertThat(onNodeWithTag(ROW_TAG).fetchSemanticsNode().boundsInRoot.height).isEqualTo(94f)
        val preview = onNodeWithTag(CLASSIC_MESSAGE_ITEM_PREVIEW_TEST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertThat(preview.boundsInRoot.top).isEqualTo(38f)
    }

    @Test
    fun `the subject takes all the width the date leaves before it is cut`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme {
                ClassicMessageItem(
                    state = message().copy(
                        subject = "Quarterly report draft",
                        formattedReceivedAt = "11:51 AM",
                        hasAttachments = true,
                    ),
                    preferences = preferences(),
                    accountIndicator = null,
                    onClick = {},
                    onLongClick = {},
                    onAvatarClick = {},
                    onFavouriteChange = {},
                    // the Android reference phone width (1080 px at density 2.5), where the released row shows
                    // this subject whole
                    modifier = Modifier.width(432.dp),
                )
            }
        }

        val layouts = mutableListOf<TextLayoutResult>()
        val subject = onNodeWithTag(
            CLASSIC_MESSAGE_ITEM_FIRST_LINE_TEST_TAG,
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        subject.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        // the subject box is as wide as the whole subject set on one line, so none of it is cut
        val wholeSubjectWidth = layouts.single().multiParagraph.intrinsics.maxIntrinsicWidth
        assertThat(subject.boundsInRoot.width).isGreaterThanOrEqualTo(wholeSubjectWidth)
    }

    private fun message() = MessageItemUi(
        state = MessageItemUi.State.Read,
        id = "fixture-1",
        messageReference = "controlled-reference",
        account = Account(AccountIdFactory.create(), Color.Blue),
        senders = ComposedAddressUi("Controlled sender", avatar = Avatar.Monogram("C"), color = Color(0xFF1E88E5)),
        subject = "Controlled subject",
        excerpt = "Body of the message, long enough to wrap onto the second preview line of the row ".repeat(4),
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
        excerptLines = 2,
        dateTimeFormat = MessageListDateTimeFormat.Contextual,
        itemStyle = MessageListItemStyle.Classic,
    )

    private companion object {
        const val ROW_TAG = "classic-row"
    }
}
