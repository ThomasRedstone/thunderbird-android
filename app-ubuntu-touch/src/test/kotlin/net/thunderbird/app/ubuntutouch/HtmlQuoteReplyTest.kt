package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.startsWith
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.Multipart
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.console.ConsoleLogSink
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

/** Replies and forwards of an HTML original send the original's HTML quoted by Thunderbird's own quote code. */
class HtmlQuoteReplyTest {
    @get:Rule val directory = TemporaryFolder()
    private var previousMime: File? = null
    private lateinit var database: MailDatabase
    private lateinit var stores: UtMessageStoreProvider
    private lateinit var account: UtMailAccount
    private lateinit var bodyHtml: MessageBodyHtml

    @Before
    fun setup() {
        previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        val koin = startKoin {
            modules(
                appCompositionDiModule,
                messageHtmlDiModule,
                module { single<Logger> { DefaultLogger(sink = ConsoleLogSink()) } },
            )
        }.koin
        runBlocking { initializeBundledFeatureFlags(koin) }
        bodyHtml = koin.get()
        database = MailDatabase(directory.root.toPath().resolve("mail.sqlite"))
        stores = UtMessageStoreProvider(directory.root.toPath(), TestLogger())
        val server = ServerSettings(
            "imap",
            "localhost",
            993,
            ConnectionSecurity.SSL_TLS_REQUIRED,
            AuthType.PLAIN,
            "fixture",
            null,
            null,
        )
        account = UtMailAccount(
            AccountIdFactory.create(),
            "Fixture",
            "fixture@example.invalid",
            server,
            server.copy(type = "smtp", port = 465),
            UUID.randomUUID().toString(),
        ).also { AccountSettingsStorage(database).insert(it) }
        stores.seedMessage(account.id, "html", htmlOriginal())
        stores.seedMessage(account.id, "plain", plainOriginal())
    }

    @After
    fun cleanup() {
        stores.close()
        database.close()
        BinaryTempFileBody.setTempDirectory(previousMime)
        stopKoin()
    }

    @Test
    fun `a reply to an HTML original sends alternative text and HTML with the original quoted`() {
        val sent = respond("html", ResponseMode.REPLY, "Typed a < b & c")

        val alternative = sent.body as Multipart
        assertThat(sent.mimeType).isEqualTo("multipart/alternative")
        assertThat(alternative.count).isEqualTo(2)
        assertThat(alternative.getBodyPart(0).mimeType).isEqualTo("text/plain")
        assertThat(alternative.getBodyPart(1).mimeType).isEqualTo("text/html")
        val text = textOf(alternative, 0)
        assertThat(text).startsWith("Typed a < b & c")
        assertThat(text).contains("sender@example.invalid wrote:")
        assertThat(text).contains("> Hello world")
        val html = textOf(alternative, 1)
        assertThat(html).contains("<div class=\"gmail_quote\">")
        assertThat(html).contains("sender@example.invalid wrote:")
        assertThat(html).contains("<blockquote class=\"gmail_quote\"")
        assertThat(html).contains("Hello <b>world</b>")
        assertThat(html).contains("</blockquote></div>")
        // The reply goes above the quote and the quote's own markup stays intact.
        assertThat(html.indexOf("Typed") in 0 until html.indexOf("gmail_quote")).isEqualTo(true)
    }

    @Test
    fun `the text the user typed is escaped in the HTML part`() {
        val html = htmlOf(respond("html", ResponseMode.REPLY, "1 < 2 & 3 > 2 <script>x</script>"))
        assertThat(html).contains("1 &lt; 2 &amp; 3 &gt; 2 &lt;script&gt;x&lt;/script&gt;")
        assertThat(html).doesNotContain("<script>x")
    }

    @Test
    fun `a forward of an HTML original carries the original header and its HTML`() {
        val sent = respond("html", ResponseMode.FORWARD, "FYI & see below")

        val alternative = sent.body as Multipart
        assertThat(sent.mimeType).isEqualTo("multipart/alternative")
        assertThat(textOf(alternative, 0)).contains(UtQuoteResources.messageHeaderSeparator())
        val html = textOf(alternative, 1)
        assertThat(html).contains("FYI &amp; see below")
        assertThat(html).contains("<hr")
        assertThat(html).contains("<b>${UtQuoteResources.messageHeaderFrom()}</b>")
        assertThat(html).contains("sender@example.invalid")
        assertThat(html).contains("<b>${UtQuoteResources.messageHeaderSubject()}</b>")
        assertThat(html).contains("Fixture")
        assertThat(html).contains("Hello <b>world</b>")
        assertThat(html).doesNotContain("gmail_quote")
    }

    @Test
    fun `a reply to a plain-text original stays plain text`() {
        val sent = respond("plain", ResponseMode.REPLY, "Typed")

        assertThat(sent.mimeType).isEqualTo("text/plain")
        assertThat(OutgoingDraftExtras(database).quotedHtml(lastDraft)).isNull()
        val text = engineMessageExtractor.getTextFromPart(sent)!!
        assertThat(text).startsWith("Typed")
        assertThat(text).contains("> Plain words")
    }

    @Test
    fun `a quote the user edited is not sent as stale HTML`() {
        val id = ResponseDraftFactory(database, stores, null, { UtPrivacySettings() }, bodyHtml)
            .create(account.id, "INBOX", "html", ResponseMode.REPLY)
        val store = OutgoingMailStore(database)
        val seeded = store.get(account.id, id).body
        store.save(account.id, id, "to@example.invalid", "Re: Fixture", seeded.replace("> Hello world", "> Changed"))

        assertThat(store.build(account, id).mimeType).isEqualTo("text/plain")
    }

    private lateinit var lastDraft: String

    private fun respond(uid: String, mode: ResponseMode, typed: String): MimeMessage {
        val factory = ResponseDraftFactory(database, stores, null, { UtPrivacySettings() }, bodyHtml)
        val id = factory.create(account.id, "INBOX", uid, mode)
        lastDraft = id
        val store = OutgoingMailStore(database)
        val seeded = store.get(account.id, id).body
        store.save(account.id, id, "to@example.invalid", "Subject", typed + seeded)
        return store.build(account, id)
    }

    private fun textOf(multipart: Multipart, index: Int) =
        engineMessageExtractor.getTextFromPart(multipart.getBodyPart(index))!!

    private fun htmlOf(message: MimeMessage) = textOf(message.body as Multipart, 1)

    private fun htmlOriginal() = "From: sender@example.invalid\r\nTo: fixture@example.invalid\r\nSubject: Fixture\r\n" +
        "Message-ID: <orig@example.invalid>\r\nContent-Type: multipart/alternative; boundary=alt\r\n\r\n" +
        "--alt\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nHello world\r\n" +
        "--alt\r\nContent-Type: text/html; charset=utf-8\r\n\r\n" +
        "<html><body><p>Hello <b>world</b></p></body></html>\r\n--alt--\r\n"

    private fun plainOriginal() = "From: sender@example.invalid\r\nTo: fixture@example.invalid\r\n" +
        "Subject: Plain\r\nMessage-ID: <plain@example.invalid>\r\nContent-Type: text/plain\r\n\r\nPlain words\r\n"
}
