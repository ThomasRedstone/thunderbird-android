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
import net.thunderbird.app.composition.appCompositionModule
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

    @Before
    fun setUp() {
        previousMime = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.newFolder("mime"))
        val koin = startKoin {
            modules(
                appCompositionModule,
                messageHtmlModule,
                module {
                    single<Logger> { DefaultLogger(sink = ConsoleLogSink()) }
                },
            )
        }.koin
        runBlocking { initializeBundledFeatureFlags(koin) }
        flags = koin.get()
        testSubject = koin.get()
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
    fun `message without viewable parts has no html`() {
        assertThat(testSubject.render(message("application/octet-stream", "AAAA"))).isNull()
    }

    private fun message(type: String, body: String): MimeMessage = MimeMessage.parseMimeMessage(
        (
            "From: a@example.com\r\nTo: b@example.com\r\nSubject: s\r\nMIME-Version: 1.0\r\n" +
                "Content-Type: $type; charset=utf-8\r\n\r\n$body"
            ).byteInputStream(),
        false,
    )
}
