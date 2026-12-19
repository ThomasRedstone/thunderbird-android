package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResponseDraftFactoryTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `reply uses Reply-To and quotes Unicode with safe threading`() = withFactory { testSubject ->
        val seed = testSubject.seed(
            message(),
            "Hello λ\r\nSecond line",
            listOf("self@example.invalid"),
            ResponseMode.REPLY,
        )
        assertThat(Address.parse(seed.to).map { it.address }).isEqualTo(listOf("reply@example.invalid"))
        assertThat(seed.cc).isEqualTo("")
        assertThat(seed.subject).isEqualTo("Re: Fixture")
        assertThat(seed.body).isEqualTo("\n\nsender@example.invalid wrote:\n> Hello λ\n> Second line")
        assertThat(seed.inReplyTo).isEqualTo("<parent@example.invalid>")
        assertThat(seed.references).isEqualTo("<root@example.invalid> <parent@example.invalid>")
    }

    @Test
    fun `a reply follows the account quote prefix`() = withFactory { testSubject ->
        val seed = testSubject.seed(message(), "Body", listOf("self@example.invalid"), ResponseMode.REPLY) {
            it.copy(quotePrefix = "| ")
        }
        assertThat(seed.body).isEqualTo("\n\nsender@example.invalid wrote:\n| Body")
    }

    @Test
    fun `a reply with the header quote style carries the original message header`() = withFactory { testSubject ->
        val seed = testSubject.seed(message(), "Body", listOf("self@example.invalid"), ResponseMode.REPLY) {
            it.copy(quoteStyle = QuoteStyle.HEADER)
        }
        assertThat(seed.body.startsWith("\n\n")).isTrue()
        assertThat(seed.body.contains(UtQuoteResources.messageHeaderSeparator())).isTrue()
        assertThat(seed.body.contains("> ")).isFalse()
    }

    @Test
    fun `reply after the quote puts the cursor below the quote`() = withFactory { testSubject ->
        val seed = testSubject.seed(message(), "Body", listOf("self@example.invalid"), ResponseMode.REPLY) {
            it.copy(isReplyAfterQuote = true)
        }
        assertThat(seed.body).isEqualTo("sender@example.invalid wrote:\n> Body\n\n")
    }

    @Test
    fun `reply after the quote does not apply to the header style or to forwards`() = withFactory { testSubject ->
        val header = testSubject.seed(message(), "Body", listOf("self@example.invalid"), ResponseMode.REPLY) {
            it.copy(isReplyAfterQuote = true, quoteStyle = QuoteStyle.HEADER)
        }
        assertThat(header.body.startsWith("\n\n")).isTrue()
        val forward = testSubject.seed(message(), "Body", listOf("self@example.invalid"), ResponseMode.FORWARD) {
            it.copy(isReplyAfterQuote = true)
        }
        assertThat(forward.body.startsWith("\n")).isTrue()
        assertThat(forward.body.contains(UtQuoteResources.messageHeaderSeparator())).isTrue()
    }

    @Test
    fun `reply all excludes configured identities deduplicates and never copies Bcc`() = withFactory { testSubject ->
        val seed = testSubject.seed(
            message(),
            "Body",
            listOf("self@example.invalid", "alias@example.invalid"),
            ResponseMode.REPLY_ALL,
        )
        assertThat(Address.parse(seed.to).map { it.address.lowercase() })
            .isEqualTo(
                listOf(
                    "reply@example.invalid",
                    "sender@example.invalid",
                    "other@example.invalid",
                    "reply@example.invalid",
                ),
            )
        assertThat((seed.to + seed.cc).contains("blind@example.invalid")).isFalse()
        assertThat(seed.toString()).isEqualTo("ResponseSeed(redacted)")
    }

    @Test
    fun `self reply uses original recipients and retains subject prefix`() = withFactory { testSubject ->
        val source = MimeMessage.parseMimeMessage(
            (
                "From: self@example.invalid\r\nTo: self@example.invalid, other@example.invalid\r\n" +
                    "Subject: re: Existing\r\n\r\nBody"
                ).byteInputStream(),
            true,
            silentEngineLogger,
        )
        val seed = testSubject.seed(source, "Body", listOf("self@example.invalid"), ResponseMode.REPLY)
        assertThat(Address.parse(seed.to).map { it.address })
            .isEqualTo(listOf("self@example.invalid", "other@example.invalid"))
        assertThat(seed.subject).isEqualTo("re: Existing")
        assertThat(seed.inReplyTo).isEqualTo("")
    }

    @Test
    fun `forward references only the forwarded message and copies no recipients`() = withFactory { testSubject ->
        val seed = testSubject.seed(message(), "Source body", listOf("self@example.invalid"), ResponseMode.FORWARD)
        assertThat(seed.to).isEqualTo("")
        assertThat(seed.cc).isEqualTo("")
        assertThat(seed.subject).isEqualTo("Fwd: Fixture")
        assertThat(seed.inReplyTo).isEqualTo("<parent@example.invalid>")
        assertThat(seed.references).isEqualTo("<parent@example.invalid>")
        assertThat(seed.body.contains("From: sender@example.invalid")).isTrue()
        assertThat(seed.body.endsWith("Source body")).isTrue()
        assertThat(seed.body.contains("blind@example.invalid")).isFalse()
    }

    @Test
    fun `reply threading follows the shared Thunderbird rules`() = withFactory { testSubject ->
        val source = message()
        val seed = testSubject.seed(source, "", emptyList(), ResponseMode.REPLY)
        assertThat(seed.inReplyTo).isEqualTo("<parent@example.invalid>")
        assertThat(seed.references).isEqualTo("<root@example.invalid> <parent@example.invalid>")
    }

    @Test
    fun `list post is used before sender without copying mailto query recipients`() = withFactory { testSubject ->
        val source = MimeMessage.parseMimeMessage(
            (
                "From: sender@example.invalid\r\n" +
                    "List-Post: <mailto:list+tag@example.invalid?bcc=hidden@example.invalid>, " +
                    "<mailto:alternative@example.invalid>\r\n" +
                    "To: self@example.invalid\r\nSubject: List\r\n\r\nBody"
                ).byteInputStream(),
            true,
            silentEngineLogger,
        )
        val seed = testSubject.seed(source, "Body", listOf("self@example.invalid"), ResponseMode.REPLY)
        assertThat(Address.parse(seed.to).map { it.address }).isEqualTo(listOf("list+tag@example.invalid"))
        assertThat(seed.to.contains("hidden")).isFalse()
    }

    @Test
    fun `a reply or forward goes out from the identity the original was sent to`() = withFactory { testSubject ->
        val owner = account("self@example.invalid")
        val default =
            StoredIdentity("default", net.thunderbird.core.android.account.Identity(email = "self@example.invalid"))
        val alias =
            StoredIdentity("alias", net.thunderbird.core.android.account.Identity(email = "alias@example.invalid"))
        val toAlias = MimeMessage.parseMimeMessage(
            "From: a@example.invalid\r\nTo: Alias <alias@example.invalid>\r\nSubject: S\r\n\r\nBody".byteInputStream(),
            true,
            silentEngineLogger,
        )
        val toDefault = MimeMessage.parseMimeMessage(
            "From: a@example.invalid\r\nTo: self@example.invalid\r\nSubject: S\r\n\r\nBody".byteInputStream(),
            true,
            silentEngineLogger,
        )
        val identities = listOf(default, alias)
        assertThat(testSubject.identityFor(toAlias, owner, listOf(owner), identities)).isEqualTo(alias)
        assertThat(testSubject.identityFor(toDefault, owner, listOf(owner), identities)).isEqualTo(null)
    }

    @Test
    fun `HTML plus text attachment never exposes the attachment as a reply body`() = withFactory {
        val source = MimeMessage.parseMimeMessage(
            (
                "Content-Type: multipart/mixed; boundary=b\r\n\r\n--b\r\nContent-Type: text/html\r\n\r\n" +
                    "<p>HTML body</p>\r\n--b\r\nContent-Type: text/plain\r\n" +
                    "Content-Disposition: attachment; filename=private.txt\r\n\r\nPrivate attachment\r\n--b--\r\n"
                )
                .byteInputStream(),
            true,
            silentEngineLogger,
        )
        assertThat(plainTextBody(source)).isEqualTo(null)
    }

    @Test
    fun `multiple inline text parts keep order and exclude attachments`() = withFactory {
        val source = MimeMessage.parseMimeMessage(
            (
                "Content-Type: multipart/mixed; boundary=b\r\n\r\n--b\r\nContent-Type: text/plain\r\n\r\nFirst\r\n" +
                    "--b\r\nContent-Type: text/plain\r\nContent-Disposition: attachment; filename=file.txt\r\n\r\n" +
                    "Attachment\r\n--b\r\nContent-Type: text/plain\r\n\r\nSecond\r\n--b--\r\n"
                ).byteInputStream(),
            true,
            silentEngineLogger,
        )
        assertThat(plainTextBody(source)).isEqualTo("First\nSecond")
    }

    @Test
    fun `a stored draft seeds the buffer with its recipients, threading and body`() = withFactory { testSubject ->
        val seed = testSubject.draftSeed(message(), "Line one\r\nLine two")
        assertThat(seed.to).isEqualTo("self@example.invalid, other@example.invalid, REPLY@example.invalid")
        assertThat(seed.cc).isEqualTo("alias@example.invalid, copy@example.invalid, OTHER@example.invalid")
        assertThat(seed.bcc).isEqualTo("blind@example.invalid")
        assertThat(seed.subject).isEqualTo("Fixture")
        assertThat(seed.body).isEqualTo("Line one\nLine two")
        assertThat(seed.references).isEqualTo("<root@example.invalid>")
    }

    @Test
    fun `the draft header picks the identity by address, then by name`() = withFactory { testSubject ->
        val first = StoredIdentity("1", Identity(name = "First", email = "me@example.invalid"))
        val second = StoredIdentity("2", Identity(name = "Second", email = "ME@example.invalid"))
        fun draft(header: String?) = MimeMessage.parseMimeMessage(
            ((header?.let { "X-K9mail-Identity: $it\r\n" } ?: "") + "Subject: S\r\n\r\nB").byteInputStream(),
            true,
            silentEngineLogger,
        )
        val both = listOf(first, second)
        assertThat(testSubject.draftIdentity(draft("!l=1&n=Second&e=me%40example.invalid"), both)).isEqualTo(second)
        assertThat(testSubject.draftIdentity(draft("!l=1&n=Other&e=me%40example.invalid"), both)).isEqualTo(first)
        assertThat(testSubject.draftIdentity(draft("!l=1&e=nobody%40example.invalid"), both)).isEqualTo(null)
        assertThat(testSubject.draftIdentity(draft(null), both)).isEqualTo(null)
    }

    private fun withFactory(block: (ResponseDraftFactory) -> Unit) {
        val previous = BinaryTempFileBody.getTempDirectory()
        try {
            BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
            MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
                UtMessageStoreProvider(
                    directory.root.toPath(),
                    net.thunderbird.components.core.logging.testing.TestLogger(),
                )
                    .use { stores -> block(ResponseDraftFactory(database, stores)) }
            }
        } finally {
            BinaryTempFileBody.setTempDirectory(previous)
        }
    }

    private fun message() = MimeMessage.parseMimeMessage(
        (
            "From: sender@example.invalid\r\nReply-To: Reply <reply@example.invalid>\r\n" +
                "To: self@example.invalid, other@example.invalid, REPLY@example.invalid\r\n" +
                "Cc: alias@example.invalid, copy@example.invalid, OTHER@example.invalid\r\n" +
                "Bcc: blind@example.invalid\r\nSubject: Fixture\r\nMessage-ID: <parent@example.invalid>\r\n" +
                "References: <root@example.invalid>\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nBody"
            )
            .byteInputStream(),
        true,
        silentEngineLogger,
    )
}

/** The first address is the account the response is made from; the rest are its other UT accounts. */
private fun ResponseDraftFactory.seed(
    message: com.fsck.k9.mail.Message,
    text: String,
    own: List<String>,
    mode: ResponseMode,
    withSettings: (
        net.thunderbird.core.android.account.LegacyAccount,
    ) -> net.thunderbird.core.android.account.LegacyAccount = { it },
): ResponseSeed {
    val accounts = (own.ifEmpty { listOf("nobody@example.invalid") }).mapIndexed { index, address ->
        UtMailAccount(
            net.thunderbird.feature.account.AccountIdFactory.create(),
            "Account $index",
            address,
            server("imap", 993),
            server("smtp", 465),
            "key-$index",
        )
    }
    return seed(message, text, accounts, accounts.first().id, mode, null, withSettings)
}

private fun server(kind: String, port: Int) = com.fsck.k9.mail.ServerSettings(
    kind,
    "localhost",
    port,
    com.fsck.k9.mail.ConnectionSecurity.SSL_TLS_REQUIRED,
    com.fsck.k9.mail.AuthType.PLAIN,
    "fixture",
    null,
    null,
)

private fun account(address: String) = UtMailAccount(
    net.thunderbird.feature.account.AccountIdFactory.create(),
    "Account",
    address,
    server("imap", 993),
    server("smtp", 465),
    "key",
)
