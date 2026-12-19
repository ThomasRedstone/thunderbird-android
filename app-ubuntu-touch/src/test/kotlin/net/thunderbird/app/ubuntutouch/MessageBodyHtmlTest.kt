package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.mail.internet.MimeMessage
import java.io.File
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.composition.appCompositionDiModule
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.console.ConsoleLogSink
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.featureflag.keys.GeneratedFeatureFlagKey
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class MessageBodyHtmlTest {
    @get:Rule
    val directory = TemporaryFolder()
    private var previousMime: File? = null
    private lateinit var testSubject: MessageBodyHtml
    private lateinit var flags: FeatureFlagProvider
    private lateinit var htmlFactory: com.fsck.k9.message.html.HtmlProcessorFactory

    @Before
    fun setUp() {
        previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        val graph = listOf(
            appCompositionDiModule,
            messageHtmlDiModule,
            module {
                single<Logger> { DefaultLogger(sink = ConsoleLogSink()) }
            },
        )
        val koin = startKoin { modules(graph) }.koin
        runBlocking { initializeBundledFeatureFlags(koin) }
        flags = koin.get()
        testSubject = koin.get()
        htmlFactory = koin.get()
    }

    @After
    fun tearDown() {
        BinaryTempFileBody.setTempDirectory(previousMime)
        stopKoin()
    }

    @Test
    fun `bundled catalog default enables the new reader styles`() {
        assertThat(flags.provide(GeneratedFeatureFlagKey.USE_NEW_MESSAGE_READER_CSS_STYLES))
            .isEqualTo(FeatureFlagResult.Enabled)
    }

    @Test
    fun `html part is sanitized and styled for display`() {
        val html = testSubject.render(
            message(
                "text/html",
                "<html><body><p onclick=\"x()\">Hello <b>there</b></p><script>alert(1)</script></body></html>",
            ),
        )

        assertThat(html).isNotNull()
        val document = Jsoup.parse(html!!)
        assertThat(document.select("script").size).isEqualTo(0)
        assertThat(document.select("p").attr("onclick")).isEqualTo("")
        assertThat(document.select("b").text()).isEqualTo("there")
        assertThat(document.body().classNames()).contains("mail-demo-thomasredstone__message-viewer")
        assertThat(document.head().select("meta[name=viewport]").size).isEqualTo(1)
    }

    @Test
    fun `plain text part is converted to html with links`() {
        val html = testSubject.render(message("text/plain", "See https://example.com/a for <details>\n"))

        val document = Jsoup.parse(html!!)
        assertThat(document.select("a[href=https://example.com/a]").size).isEqualTo(1)
        assertThat(document.body().text()).contains("<details>")
        assertThat(html).doesNotContain("<details>")
    }

    @Test
    fun `plain text is monospace only when the fixed width font setting is on`() {
        val plain = message("text/plain", "col1   col2\n")

        val proportional = MessageBodyHtml(htmlFactory) { false }.render(plain)!!
        val fixed = MessageBodyHtml(htmlFactory) { true }.render(plain)!!

        assertThat(proportional).doesNotContain("monospace")
        assertThat(fixed).contains("font-family: monospace")
    }

    @Test
    fun `the setting is read at every render`() {
        var fixed = false
        val subject = MessageBodyHtml(htmlFactory) { fixed }
        val plain = message("text/plain", "x\n")

        assertThat(subject.render(plain)!!).doesNotContain("monospace")
        fixed = true
        assertThat(subject.render(plain)!!).contains("monospace")
    }

    @Test
    fun `message without viewable parts has no html`() {
        assertThat(testSubject.render(message("application/octet-stream", "AAAA"))).isNull()
    }

    @Test
    fun `embedded cid pictures become data URIs and svg or oversized parts do not`() {
        val png = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        val big = java.util.Base64.getMimeEncoder().encodeToString(ByteArray(InlineImages.MAX_IMAGE_BYTES + 1))
        val raw = "From: a@example.com\r\nTo: b@example.com\r\nSubject: s\r\nMIME-Version: 1.0\r\n" +
            "Content-Type: multipart/related; boundary=B\r\n\r\n" +
            "--B\r\nContent-Type: text/html; charset=utf-8\r\n\r\n" +
            listOf("logo", "vector", "big", "none").joinToString("", "<p>", "</p>\r\n") { "<img src=\"cid:$it@x\">" } +
            part(
                "image/png",
                "logo@x",
                png,
            ) + part("image/svg+xml", "vector@x", png) + part("image/png", "big@x", big) +
            "--B--\r\n"

        val html = testSubject.render(MimeMessage.parseMimeMessage(raw.byteInputStream(), false, silentEngineLogger))

        val sources = Jsoup.parse(html!!).select("img").map { it.attr("src") }
        assertThat(sources).isEqualTo(listOf("data:image/png;base64,$png", "cid:vector@x", "cid:big@x", "cid:none@x"))
    }

    private fun part(type: String, id: String, base64: String) =
        "--B\r\nContent-Type: $type\r\nContent-ID: <$id>\r\nContent-Transfer-Encoding: base64\r\n\r\n$base64\r\n"

    private fun message(type: String, body: String): MimeMessage = MimeMessage.parseMimeMessage(
        (
            "From: a@example.com\r\nTo: b@example.com\r\nSubject: s\r\nMIME-Version: 1.0\r\n" +
                "Content-Type: $type; charset=utf-8\r\n\r\n$body"
            ).byteInputStream(),
        false,
        silentEngineLogger,
    )
}
