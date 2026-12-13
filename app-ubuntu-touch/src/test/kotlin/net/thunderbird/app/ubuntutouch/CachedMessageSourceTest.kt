package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import com.fsck.k9.mail.MessageDownloadState
import com.fsck.k9.mail.internet.BinaryTempFileBody
import java.util.Base64
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedMessageSourceTest {
    @get:Rule val directory = TemporaryFolder()
    private var previousTempDirectory: java.io.File? = null

    @Before
    fun prepare() {
        previousTempDirectory = BinaryTempFileBody.getTempDirectory()
        BinaryTempFileBody.setTempDirectory(directory.root)
    }

    @After
    fun restore() = BinaryTempFileBody.setTempDirectory(previousTempDirectory)

    /** A message with a binary attachment, three source pages long once Thunderbird serialises it. */
    private fun fixture(): String {
        val payload = ByteArray(SOURCE_PAGE_BYTES * 2) { ((it * 31) xor (it ushr 8) xor (it ushr 16)).toByte() }
        return "Subject: Source fixture\r\nContent-Type: multipart/mixed; boundary=fixture\r\n\r\n" +
            "--fixture\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
            "--fixture\r\nContent-Type: application/octet-stream; name=fixture.bin\r\n" +
            "Content-Disposition: attachment; filename=fixture.bin\r\nContent-Transfer-Encoding: base64\r\n\r\n" +
            Base64.getMimeEncoder(76, "\r\n".toByteArray()).encodeToString(payload) + "\r\n--fixture--\r\n"
    }

    @Test
    fun `all stored message bytes are reachable in bounded pages after the store reopens`() {
        val account = AccountIdFactory.create()
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { it.seedMessage(account, "1", fixture()) }
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            val expected = java.io.ByteArrayOutputStream().also {
                stores.withStoredMessage(account, "INBOX", "1") { message -> message.writeTo(it) }
            }.toByteArray()
            var offset: Long? = 0
            val source = StringBuilder()
            var pages = 0
            while (offset != null) {
                val testSubject = storedMessageSource(stores, account, "INBOX", "1", offset)
                assertThat(testSubject.sizeBytes <= SOURCE_PAGE_BYTES).isTrue()
                assertThat(testSubject.totalBytes).isEqualTo(expected.size.toLong())
                assertThat(testSubject.complete).isTrue()
                assertThat(testSubject.previousOffset).isEqualTo(if (offset == 0L) null else offset - SOURCE_PAGE_BYTES)
                source.append(testSubject.text)
                offset = testSubject.nextOffset
                pages++
            }
            assertThat(pages > 2).isTrue()
            assertThat(source.toString()).isEqualTo(escapedSourceBytes(expected))
            // Thunderbird's serialisation keeps the stored headers and the attachment bytes.
            assertThat(String(expected, Charsets.ISO_8859_1).contains("Subject: Source fixture")).isTrue()
            listOf(-1L, 1L, Long.MAX_VALUE, SOURCE_PAGE_BYTES * 100L).forEach {
                assertThat(runCatching { storedMessageSource(stores, account, "INBOX", "1", it) }.isFailure).isTrue()
            }
            assertThat(
                runCatching { storedMessageSource(stores, AccountIdFactory.create(), "INBOX", "1", 0) }.isFailure,
            ).isTrue()
            assertThat(runCatching { storedMessageSource(stores, account, "Archive", "1", 0) }.isFailure).isTrue()
            assertThat(runCatching { storedMessageSource(stores, account, "INBOX", "missing", 0) }.isFailure).isTrue()
        }
    }

    @Test
    fun `envelope-only message is identified without pretending a full message was downloaded`() {
        UtMessageStoreProvider(directory.root.toPath(), TestLogger()).use { stores ->
            val account = AccountIdFactory.create()
            stores.seedMessage(
                account,
                "1",
                "Subject: Envelope\r\n\r\n",
                state = MessageDownloadState.ENVELOPE,
            )
            val testSubject = storedMessageSource(stores, account, "INBOX", "1", 0)
            assertThat(testSubject.complete).isEqualTo(false)
            assertThat(testSubject.nextOffset).isEqualTo(null)
            assertThat(testSubject.previousOffset).isEqualTo(null)
            assertThat(testSubject.toString()).isEqualTo("MailSourcePage(redacted)")
        }
    }

    @Test
    fun `source escaping preserves printable ASCII and newlines while making control and bidi bytes explicit`() {
        val testSubject = escapedSourceBytes(byteArrayOf(0, 9, 10, 13, 27, 65, 92, 127, -1))
        assertThat(testSubject).isEqualTo("\\x00\\x09\n\\x0d\\x1bA\\\\\\x7f\\xff")
        assertThat(escapedSourceBytes("‮".toByteArray())).isEqualTo("\\xe2\\x80\\xae")
    }
}
