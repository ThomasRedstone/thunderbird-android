package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.mail.message.list.domain.model.SortType
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import org.junit.Test

class CanonicalMessageListAdapterTest {
    private val account = AccountIdFactory.create()
    private val folder = MailFolder("INBOX", "Inbox")

    @Test
    fun `cache projection preserves folder message flags sort and selected identity`() {
        val testSubject = LiveMailState(
            accounts = emptyList(),
            account = account,
            folder = folder,
            messages = listOf(
                MailSummary("one", "First", "Alice", unread = true, starred = true),
                MailSummary("two", "Second", "Bob", unread = false),
            ),
            sort = MailSort.SUBJECT,
            selection = MailSelection(true, setOf(MailMessageKey(account, folder.id, "two"))),
        )

        val result = checkNotNull(testSubject.canonicalMessageList())

        assertThat(result.metadata.folder?.id).isEqualTo("INBOX")
        assertThat(result.metadata.isReady).isEqualTo(true)
        assertThat(result.metadata.paging.endReached).isEqualTo(true)
        assertThat(result.metadata.folder?.account?.id).isEqualTo(account)
        assertThat(result.metadata.sortCriteriaPerAccount[account]?.primary).isEqualTo(SortType.SubjectAsc)
        assertThat(result.messages.map { it.messageReference }).isEqualTo(listOf("one", "two"))
        assertThat(result.messages.map { it.state }).isEqualTo(
            listOf(MessageItemUi.State.Unread, MessageItemUi.State.Read),
        )
        assertThat(result.messages.map { it.starred }).isEqualTo(listOf(true, false))
        assertThat(result.messages.map { it.selected }).isEqualTo(listOf(false, true))
        assertThat(result.messages.map { it.excerpt }).isEqualTo(listOf("", ""))
    }

    @Test
    fun `projection is unavailable without a single active folder list`() {
        val list = LiveMailState(emptyList(), account = account, folder = folder)

        assertThat(list.copy(account = null).canonicalMessageList()).isNull()
        assertThat(list.copy(folder = null).canonicalMessageList()).isNull()
        assertThat(list.copy(searchScope = CachedSearchScope.ALL_ACCOUNTS).canonicalMessageList()).isNull()
        assertThat(
            list.copy(content = MailContent(MailSummary("one", "Subject", "Sender", false), "Body", true))
                .canonicalMessageList(),
        ).isNull()
    }

    @Test
    fun `legacy bridge emits only messages for the requested account and folder`() = runBlocking {
        val listed = LiveMailState(
            accounts = emptyList(),
            account = account,
            folder = folder,
            messages = listOf(MailSummary("one", "First", "Alice", unread = true)),
        )
        val source = MutableStateFlow(listed)
        val expected = checkNotNull(listed.canonicalMessageList())
        val testSubject = CachedMessageListBridge(source)

        val matching = testSubject.loadMessages(expected.preferences, expected.metadata)
        assertThat(matching.first().map { it.messageReference }).isEqualTo(listOf("one"))
        source.value = listed.copy(folder = MailFolder("Archive", "Archive"))
        assertThat(matching.first()).isEqualTo(emptyList())
        source.value = listed.copy(account = AccountIdFactory.create())
        assertThat(matching.first()).isEqualTo(emptyList())
    }
}

class CanonicalMessageListContactsTest {
    private val account = AccountIdFactory.create()
    private val folder = MailFolder("INBOX", "Inbox")
    private val book = object : net.thunderbird.core.common.contact.ContactLookup {
        override fun contactFor(emailAddress: String) = when (emailAddress) {
            "alice@example.org" -> net.thunderbird.core.common.contact.ContactIdentity("Alice Archer", "file:///a.jpg")
            "bob@example.org" -> net.thunderbird.core.common.contact.ContactIdentity("Bob Brown")
            else -> null
        }
    }
    private val state = LiveMailState(
        accounts = emptyList(),
        account = account,
        folder = folder,
        messages = listOf(
            MailSummary("one", "S", "A. A.", unread = false, senderAddress = "alice@example.org"),
            MailSummary("two", "S", "Bob", unread = false, senderAddress = "bob@example.org"),
            MailSummary("three", "S", "Stranger", unread = false, senderAddress = "x@example.org"),
        ),
    )

    private fun project(options: net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings) =
        checkNotNull(state.canonicalMessageList(options))

    @Test
    fun `contact names and pictures are used when on and the book has the sender`() {
        val options = net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings(
            showContactNames = true,
            showContactPictures = true,
            contacts = book,
        )
        val result = project(options)
        assertThat(result.messages.map { it.senders.displayName })
            .isEqualTo(listOf("Alice Archer", "Bob Brown", "Stranger"))
        assertThat(result.messages[0].senders.avatar)
            .isEqualTo(net.thunderbird.feature.mail.message.list.ui.state.Avatar.Image("file:///a.jpg"))
        assertThat(
            result.messages[2].senders.avatar is net.thunderbird.feature.mail.message.list.ui.state.Avatar.Monogram,
        )
            .isEqualTo(true)
        assertThat(result.preferences.showMessageAvatar).isEqualTo(true)
    }

    @Test
    fun `nothing changes when the settings are off`() {
        val off = net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings(
            showContactNames = false,
            showContactPictures = false,
            contacts = book,
        )
        assertThat(project(off).messages.map { it.senders.displayName }).isEqualTo(listOf("A. A.", "Bob", "Stranger"))
        assertThat(project(off).messages.map { it.senders.avatar }).isEqualTo(listOf(null, null, null))
        assertThat(project(off).preferences.showMessageAvatar).isEqualTo(false)
    }

    @Test
    fun `without an address book every sender gets Thunderbird's coloured initial`() {
        val none = net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings()

        val result = project(none)

        assertThat(result.preferences.showMessageAvatar).isEqualTo(true)
        assertThat(result.messages.map { it.senders.avatar }).isEqualTo(
            listOf("A", "B", "S").map { net.thunderbird.feature.mail.message.list.ui.state.Avatar.Monogram(it) },
        )
        // ContactLetterBitmapCreator: (Address.hashCode() and MAX_VALUE) % 15 over the dark theme's 600 colours.
        assertThat(result.messages[2].senders.color)
            .isEqualTo(unknownContactColor("x@example.org", null))
        assertThat(unknownContactColor("x@example.org", null))
            .isEqualTo(androidx.compose.ui.graphics.Color(0xFF546E7A))
        assertThat(unknownContactColor("alice@example.org", "Alice"))
            .isEqualTo(androidx.compose.ui.graphics.Color(0xFFE53935))
    }

    @Test
    fun `a row lists one sender by name, flags attachments and puts the subject first by default`() {
        val testSubject = LiveMailState(
            accounts = emptyList(),
            account = account,
            folder = folder,
            messages = listOf(
                MailSummary(
                    "one",
                    "S",
                    "Alice <alice@example.org>",
                    unread = true,
                    senderAddress = "alice@example.org",
                    senderPersonal = "Alice",
                    hasAttachments = true,
                ),
                MailSummary("two", "S", "bob@example.org", unread = false, senderAddress = "bob@example.org"),
                MailSummary(
                    "three",
                    "S",
                    "A <a@example.org>, B <b@example.org>",
                    unread = false,
                    senderAddress = "a@example.org, b@example.org",
                ),
            ),
        )

        val result = checkNotNull(testSubject.canonicalMessageList())

        assertThat(result.messages.map { it.senders.displayName })
            .isEqualTo(listOf("Alice", "bob@example.org", "A <a@example.org>, B <b@example.org>"))
        assertThat(result.messages.map { it.hasAttachments }).isEqualTo(listOf(true, false, false))
        assertThat(result.messages[2].senders.color).isNull()
        assertThat(result.preferences.senderAboveSubject).isEqualTo(false)
    }
}
