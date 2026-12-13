package net.thunderbird.app.ubuntutouch

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import net.thunderbird.feature.account.AccountIdFactory

/** Frozen 0.1.27 driver; only synthetic source bytes in its own database are inspected. */
object ConfinedMessageSourceProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size in 2..3)
        val label = Files.readString(Path.of("/proc/self/attr/current")).trim().trimEnd('\u0000')
        check(args[0] == PROFILE && label == "$PROFILE (enforce)") { "Required application confinement unavailable" }
        val parent = Path.of(System.getProperty("user.home"), ".cache", "mail-demo.thomasredstone", "probes")
        when (args[1]) {
            "prepare" -> {
                require(args.size == 2)
                Files.createDirectories(parent)
                val directory = Files.createTempDirectory(
                    parent,
                    "source-runtime-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
                )
                try {
                    UtMessageStoreProvider(directory, silentEngineLogger).use {
                        it.seedMessage(account(), "1", raw())
                    }
                    verify(directory)
                    println("Enforcing cached binary source paging, escaping and scope isolation: PASS")
                    println("FIXTURE_DIR=$directory")
                } catch (failure: Throwable) {
                    cleanup(directory)
                    throw failure
                }
            }

            "reopen" -> {
                require(args.size == 3)
                val directory = requireSourceFixtureDirectory(parent, Path.of(args[2]))
                try {
                    verify(directory)
                    println("Fresh-process cached source recovery: PASS")
                } finally {
                    cleanup(directory)
                }
            }

            else -> error("Unknown source fixture mode")
        }
    }

    private fun verify(directory: Path) {
        UtMessageStoreProvider(directory, silentEngineLogger).use { stores ->
            val expected = stores.withStoredMessage(account(), "INBOX", "1") { message ->
                java.io.ByteArrayOutputStream().also { message.writeTo(it) }.toByteArray()
            }
            check(expected.size > SOURCE_PAGE_BYTES * 2)
            var offset: Long? = 0
            val text = StringBuilder()
            var pages = 0
            while (offset != null) {
                val page = storedMessageSource(stores, account(), "INBOX", "1", offset)
                check(page.complete && page.totalBytes == expected.size.toLong())
                check(page.sizeBytes <= SOURCE_PAGE_BYTES)
                text.append(page.text)
                offset = page.nextOffset
                pages++
            }
            check(
                pages == (expected.size + SOURCE_PAGE_BYTES - 1) / SOURCE_PAGE_BYTES &&
                    text.toString() == escapedSourceBytes(expected),
            )
            val foreign = AccountIdFactory.of("00000000-0000-0000-0000-000000000002")
            check(runCatching { storedMessageSource(stores, foreign, "INBOX", "1", 0) }.isFailure)
            check(runCatching { storedMessageSource(stores, account(), "Archive", "1", 0) }.isFailure)
            check(runCatching { storedMessageSource(stores, account(), "INBOX", "missing", 0) }.isFailure)
            check(runCatching { storedMessageSource(stores, account(), "INBOX", "1", Long.MAX_VALUE) }.isFailure)
        }
    }

    private fun account() = AccountIdFactory.of("00000000-0000-0000-0000-000000000001")
    private fun raw(): ByteArray = (
        "From: sender@example.invalid\r\nSubject: Source fixture\r\n" +
            "Content-Type: multipart/mixed; boundary=x\r\n\r\n--x\r\nContent-Type: text/plain\r\n\r\nBody\r\n" +
            "--x\r\nContent-Type: application/octet-stream\r\n" +
            "Content-Disposition: attachment; filename=fixture.bin\r\nContent-Transfer-Encoding: base64\r\n\r\n" +
            java.util.Base64.getMimeEncoder(76, "\r\n".toByteArray()).encodeToString(
                ByteArray(SOURCE_PAGE_BYTES * 2) { ((it * 31) xor (it ushr 8) xor (it ushr 16)).toByte() },
            ) + "\r\n--x--\r\n"
        ).toByteArray()
    private fun cleanup(directory: Path) {
        check(directory.toFile().deleteRecursively())
    }

    private const val PROFILE = "mail-demo.thomasredstone_mail-demo_0.1.27"
}

internal fun requireSourceFixtureDirectory(parent: Path, directory: Path): Path {
    require(
        directory.isAbsolute && directory.parent == parent &&
            directory.fileName.toString().startsWith("source-runtime-"),
    )
    require(!Files.isSymbolicLink(directory) && Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    require(directory.toRealPath().parent == parent.toRealPath())
    return directory
}
