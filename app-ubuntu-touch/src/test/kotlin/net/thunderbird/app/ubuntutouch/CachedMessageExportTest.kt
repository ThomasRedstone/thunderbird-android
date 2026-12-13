package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.MessageDownloadState
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.Base64
import kotlinx.coroutines.CancellationException
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CachedMessageExportTest {
    @get:Rule val directory = TemporaryFolder()
    private val account = AccountIdFactory.create()
    private val attachment = ByteArray(100003) { ((it * 31) xor (it ushr 8) xor (it ushr 16)).toByte() }
    private val raw = "From: sender@example.invalid\r\nSubject: Export fixture\r\n" +
        "Content-Type: multipart/mixed; boundary=fixture\r\n\r\n" +
        "--fixture\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nBody\r\n" +
        "--fixture\r\nContent-Type: application/octet-stream\r\n" +
        "Content-Disposition: attachment; filename=fixture.bin\r\n" +
        "Content-Transfer-Encoding: base64\r\n\r\n" +
        Base64.getMimeEncoder(76, "\r\n".toByteArray()).encodeToString(attachment) +
        "\r\n--fixture--\r\n"

    private fun stores() = UtMessageStoreProvider(directory.root.toPath(), TestLogger())

    private fun serialised(stores: UtMessageStoreProvider): ByteArray =
        stores.withStoredMessage(account, "INBOX", "1") { message ->
            java.io.ByteArrayOutputStream().also { message.writeTo(it) }.toByteArray()
        }

    @Test
    fun `export is the stored message with every attachment byte under a private lease after the store closes`() {
        val exports = directory.root.toPath().resolve("exports")
        var expected = ByteArray(0)
        val prepared = withBinaryTempDirectory(directory.newFolder("mime")) {
            stores().use { stores ->
                stores.seedMessage(account, "1", raw)
                expected = serialised(stores)
                CachedMessageExport(stores, exports).prepare(account, "INBOX", "1")
            }
        }
        assertThat(prepared.displayName).isEqualTo("message.eml")
        assertThat(prepared.mimeType).isEqualTo("message/rfc822")
        assertThat(prepared.sizeBytes).isEqualTo(expected.size.toLong())
        assertThat(Files.readAllBytes(prepared.file).toList()).isEqualTo(expected.toList())
        val exported = String(Files.readAllBytes(prepared.file), Charsets.ISO_8859_1)
        assertThat(exported.contains("Subject: Export fixture")).isTrue()
        assertThat(
            exported.contains(Base64.getMimeEncoder(76, "\r\n".toByteArray()).encodeToString(attachment).take(76)),
        )
            .isTrue()
        assertThat(Files.getPosixFilePermissions(prepared.file)).isEqualTo(PosixFilePermissions.fromString("rw-------"))
        assertThat(
            Files.getPosixFilePermissions(prepared.file.parent),
        ).isEqualTo(PosixFilePermissions.fromString("rwx------"))
        prepared.close()
        Files.list(exports).use { assertThat(it.count()).isEqualTo(0L) }
    }

    @Test
    fun `partial missing or foreign messages cannot create an export`() {
        withBinaryTempDirectory(directory.newFolder("mime")) {
            stores().use { stores ->
                stores.seedMessage(account, "1", raw, state = MessageDownloadState.ENVELOPE)
                val exports = directory.root.toPath().resolve("exports")
                val testSubject = CachedMessageExport(stores, exports)
                assertThat(runCatching { testSubject.prepare(account, "INBOX", "1") }.isFailure).isTrue()
                stores.seedMessage(account, "1", raw)
                listOf(
                    Triple(AccountIdFactory.create(), "INBOX", "1"),
                    Triple(account, "Archive", "1"),
                    Triple(account, "INBOX", "missing"),
                ).forEach { (id, folder, uid) ->
                    assertThat(runCatching { testSubject.prepare(id, folder, uid) }.isFailure).isTrue()
                }
                assertThat(Files.exists(exports)).isFalse()
            }
        }
    }

    @Test
    fun `cancellation while writing removes the provisional export and preserves the stored message`() {
        withBinaryTempDirectory(directory.newFolder("mime")) {
            stores().use { stores ->
                stores.seedMessage(account, "1", raw)
                val expected = serialised(stores)
                val exports = directory.root.toPath().resolve("exports")
                var checks = 0
                val testSubject = CachedMessageExport(stores, exports)
                val result = runCatching {
                    testSubject.prepare(account, "INBOX", "1") {
                        if (++checks == 3) throw CancellationException("Synthetic cancellation")
                    }
                }
                assertThat(result.exceptionOrNull() is CancellationException).isTrue()
                Files.list(exports).use { assertThat(it.count()).isEqualTo(0L) }
                assertThat(serialised(stores).toList()).isEqualTo(expected.toList())
            }
        }
    }

    @Test
    fun `completed export is unaffected by later replacement of the stored message`() {
        withBinaryTempDirectory(directory.newFolder("mime")) {
            stores().use { stores ->
                stores.seedMessage(account, "1", raw)
                val expected = serialised(stores)
                val testSubject = CachedMessageExport(stores, directory.root.toPath().resolve("exports"))
                testSubject.prepare(account, "INBOX", "1").use { prepared ->
                    stores.seedMessage(account, "1", "Subject: Replaced\r\n\r\nReplaced")
                    assertThat(String(serialised(stores)).contains("Replaced")).isTrue()
                    assertThat(Files.readAllBytes(prepared.file).toList()).isEqualTo(expected.toList())
                }
            }
        }
    }

    @Test
    fun `filesystem failure preserves existing files and leaves the stored message intact`() {
        withBinaryTempDirectory(directory.newFolder("mime")) {
            stores().use { stores ->
                stores.seedMessage(account, "1", raw)
                val expected = serialised(stores)
                val occupied = Files.writeString(directory.root.toPath().resolve("exports"), "retained")
                val testSubject = CachedMessageExport(stores, occupied)
                assertThat(runCatching { testSubject.prepare(account, "INBOX", "1") }.isFailure).isTrue()
                assertThat(Files.readString(occupied)).isEqualTo("retained")
                assertThat(serialised(stores).toList()).isEqualTo(expected.toList())
            }
        }
    }
}
