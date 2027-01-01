package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isLessThan
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.app.ubuntutouch.MailContent
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailRecipients
import net.thunderbird.app.ubuntutouch.MailSummary
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.ResponseMode
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.readerDate
import net.thunderbird.components.ui.bolt.theme.thunderbird.ThunderbirdBoltTheme
import net.thunderbird.components.ui.testing.ComposeUiTestHarness
import net.thunderbird.components.ui.testing.ComposeUiTestScope
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderAddress
import org.junit.Test

/** The reader's chrome as Thunderbird's message view has it: app bar, subject with star, sender row with its popup. */
class ReaderTopBarTest : ComposeUiTestHarness() {
    private val account = account()
    private val content = MailContent(
        MailSummary("2", "Fixture subject", "Ada Lovelace", false, effectiveDate = DATE),
        "Body",
        true,
        recipients = MailRecipients(
            from = listOf(ReaderAddress("ada@example.invalid", "Ada Lovelace")),
            to = listOf(ReaderAddress(ACCOUNT_ADDRESS)),
        ),
    )
    private val reader = LiveMailState(
        listOf(account),
        account = account.id,
        folder = MailFolder("INBOX", "Inbox"),
        folders = listOf(MailFolder("INBOX", "Inbox"), MailFolder("Trash", "Trash")),
        trashFolder = "Trash",
        messages = listOf(MailSummary("1", "Newer", "Sender", false), content.summary),
        content = content,
    )

    @Test
    fun `the app bar has back, delete, mark unread and the overflow`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        setContent { ThunderbirdBoltTheme { LiveMailScreen(reader, onEvent = events::add) } }

        onNodeWithContentDescription("Delete").performClick()
        onNodeWithContentDescription("Mark unread").performClick()
        onNodeWithContentDescription("Navigate up").performClick()

        assertThat(events).containsExactly(
            LiveMailEvent.RefileOpen(RefileKind.DELETE),
            LiveMailEvent.ChangeFlag(Flag.SEEN, false, returnToList = true),
            LiveMailEvent.Back,
        )
        onNodeWithContentDescription("More options").assertIsDisplayed()
        onNodeWithText("Show details").assertDoesNotExist()
        onNodeWithText("Formatted view").assertDoesNotExist()
    }

    @Test
    fun `the overflow lists the message's actions in order`() = runComposeTest {
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(reader, onSave = {}, onMove = {}, onCompose = {}, onEvent = {})
            }
        }

        onNodeWithContentDescription("More options").performClick()

        assertTopToBottom(
            "Move to…",
            "Move message",
            "Copy message",
            "Move to Archive",
            "Move to Trash",
            "Show headers",
            "Export as EML",
            "Save message (.eml)",
            "View source",
            "Previous message",
            "Sync",
            "Compose",
        )
        listOf("Formatted view", "Next message", "Edit as new message", "Save attachments").forEach {
            onNodeWithText(it).assertDoesNotExist()
        }
    }

    @Test
    fun `the overflow's entries reach their routes`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        var composed = 0
        setContent {
            ThunderbirdBoltTheme {
                LiveMailScreen(reader, onCompose = { composed++ }, onEvent = events::add)
            }
        }

        listOf("View source", "Previous message", "Sync", "Compose").forEach { label ->
            onNodeWithContentDescription("More options").performClick()
            onNodeWithText(label).performClick()
            waitForIdle()
        }

        assertThat(events).containsExactly(
            LiveMailEvent.Source(),
            LiveMailEvent.OpenMessage("1"),
            LiveMailEvent.Refresh,
        )
        assertThat(composed).isEqualTo(1)
    }

    @Test
    fun `the sender row replies from its icon and opens Thunderbird's popup from its menu`() = runComposeTest {
        val events = mutableListOf<LiveMailEvent>()
        setContent { ThunderbirdBoltTheme { LiveMailScreen(reader, onEvent = events::add) } }

        onNodeWithContentDescription("Reply").performClick()
        onNodeWithContentDescription("Message actions").performClick()
        assertTopToBottom("Reply all", "Forward", "Edit as new message")
        onNodeWithText("Reply").assertDoesNotExist()
        onNodeWithText("Forward").performClick()
        onNodeWithContentDescription("Message actions").performClick()
        onNodeWithText("Edit as new message").performClick()
        waitForIdle()

        assertThat(events).containsExactly(
            LiveMailEvent.Respond(ResponseMode.REPLY),
            LiveMailEvent.Respond(ResponseMode.FORWARD),
            LiveMailEvent.Respond(ResponseMode.EDIT_AS_NEW),
        )
    }

    @Test
    fun `the header shows the name with the time beside it and to me under it, the address only in details`() =
        runComposeTest {
            setContent { ThunderbirdBoltTheme { LiveMailScreen(reader) {} } }
            val date = checkNotNull(content.readerDate())

            val name = onNodeWithText("Ada Lovelace", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
            val time = onNodeWithText(date, useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
            val toMe = onNodeWithText("to me", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot()
            val subject = onNodeWithText("Fixture subject").assertIsDisplayed().getBoundsInRoot()

            assertThat(time.left).isGreaterThan(name.right)
            assertThat(time.top).isLessThan(name.bottom)
            assertThat(toMe.top).isGreaterThan(name.bottom - 1.dp)
            assertThat(toMe.left).isEqualTo(name.left)
            assertThat(subject.bottom).isLessThan(name.top)
            onNodeWithText("Add star").assertDoesNotExist()
            onNodeWithContentDescription("Add star").assertIsDisplayed()
            onNodeWithText("ada@example.invalid", substring = true).assertDoesNotExist()

            onNodeWithText("Ada Lovelace").performClick()

            onNodeWithText("ada@example.invalid", substring = true).assertIsDisplayed()
        }

    private fun ComposeUiTestScope.assertTopToBottom(vararg labels: String) {
        val tops = labels.map { onNodeWithText(it).assertIsDisplayed().getBoundsInRoot().top }
        assertThat(tops).isEqualTo(tops.sorted())
        assertThat(tops.distinct().size).isEqualTo(labels.size)
    }

    private companion object {
        const val ACCOUNT_ADDRESS = "fixture@example.invalid"
        const val DATE = 1_700_000_000_000L

        fun account(): UtMailAccount {
            val id = AccountIdFactory.create()
            val settings = ServerSettings(
                "imap",
                "localhost",
                993,
                ConnectionSecurity.SSL_TLS_REQUIRED,
                AuthType.PLAIN,
                "fixture",
                null,
                null,
            )
            return UtMailAccount(id, "Fixture", ACCOUNT_ADDRESS, settings, settings.copy(type = "smtp"), id.toString())
        }
    }
}
