package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.internet.MimeMessage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountIdFactory

/** Runs only against synthetic private storage; never opens production accounts or a network connection. */
object ConfinedMoveRecoveryProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size in 2..3)
        val profile = "mail-demo.thomasredstone_mail-demo_0.1.37"
        check(args[0] == profile)
        check(Files.readString(Path.of("/proc/self/attr/current")).trim().trimEnd('\u0000') == "$profile (enforce)")
        val parent = Path.of(System.getProperty("user.home"), ".cache", "mail-demo.thomasredstone", "probes")
        when (args[1]) {
            "prepare", "crash", "prepare-copy" -> {
                require(args.size == 2)
                val directory = Files.createTempDirectory(
                    parent,
                    "move-runtime-",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")),
                )
                prepareFixture(
                    directory,
                    if (args[1] ==
                        "prepare-copy"
                    ) {
                        MailMoveKind.COPY
                    } else {
                        MailMoveKind.MOVE
                    },
                ) { database ->
                    if (args[1] == "crash") {
                        database.transaction {
                            database.execute("UPDATE move_payloads SET mime=?", "Uncommitted corruption".toByteArray())
                            database.execute("UPDATE mail_moves SET state='COMPLETE'")
                            println("FIXTURE_DIR=$directory")
                            println("HALTING_WITH_OPEN_TRANSACTION")
                            System.out.flush()
                            Runtime.getRuntime().halt(CRASH_EXIT)
                        }
                    }
                }
                println("Enforcing move claim and retained binary snapshot: PASS")
                println("FIXTURE_DIR=$directory")
            }

            "reopen", "reopen-copy" -> {
                require(args.size == 3)
                val directory = requireMoveFixtureDirectory(parent, Path.of(args[2]))
                verifyFixture(directory, if (args[1] == "reopen-copy") MailMoveKind.COPY else MailMoveKind.MOVE)
                cleanup(directory)
                println("Fresh-process uncertain recovery, retained pages and account isolation: PASS")
            }

            else -> error("Unknown move probe mode")
        }
    }

    internal fun prepareFixture(
        directory: Path,
        kind: MailMoveKind = MailMoveKind.MOVE,
        beforeClose: (MailDatabase) -> Unit = {},
    ) {
        MailDatabase(directory.resolve("mail.sqlite")).use { database ->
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
            val account = UtMailAccount(
                accountId(),
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                "move-fixture-key",
            )
            AccountSettingsStorage(database).insert(account)
            val binding = mailCacheBinding(account)
            val seeds = StoreTestFixtures(database, directory.toFile())
            seeds.syncedFolder(account.id, "INBOX", FolderType.INBOX, validity = 1, binding = binding)
            seeds.syncedFolder(account.id, "Archive", FolderType.REGULAR, validity = 2, binding = binding)
            seeds.saveMessage(account.id, "INBOX", "1", sourceText())
            seeds.folder(account.id, "INBOX").setMessageFlag("1", Flag.SEEN, true)
            val stores = seeds.stores
            val moves = MailMoveStore(database, stores)
            val claimed = moves.claim(moves.enqueue(MailMessageKey(account.id, "INBOX", "1"), "Archive", kind))
            check(claimed.state == MailMoveState.WORKING && claimed.attempt == 1L)
            seeds.storage(account.id, binding).createFolderUpdater().use { it.deleteFolders(listOf("INBOX")) }
            check(MailMovePayloadStore(database, stores).info(account.id, claimed.id)?.bytes == bytes().size.toLong())
            beforeClose(database)
            seeds.close()
        }
    }

    internal fun verifyFixture(directory: Path, kind: MailMoveKind = MailMoveKind.MOVE) {
        MailDatabase(directory.resolve("mail.sqlite")).use { database ->
            check(database.query("PRAGMA quick_check") { getText(0) } == listOf("ok"))
            val stores = UtMessageStoreProvider(directory, TestLogger())
            val moves = MailMoveStore(database, stores)
            val recovered = moves.list(accountId()).single()
            check(recovered.kind == kind)
            check(recovered.state == MailMoveState.UNKNOWN && recovered.uncertain && recovered.attempt == 1L)
            check(runCatching { moves.claim(recovered) }.isFailure)
            check(runCatching { moves.cancelQueued(recovered) }.isFailure)
            val payloads = MailMovePayloadStore(database, stores)
            check(payloads.info(accountId(), recovered.id) == MailMovePayloadInfo(bytes().size.toLong(), true, 42_000L))
            check(payloads.flags(accountId(), recovered.id) == setOf(Flag.SEEN, Flag.X_DOWNLOADED_FULL))
            var offset: Long? = 0L
            val expected = bytes()
            while (offset != null) {
                val current = offset
                val page = payloads.page(accountId(), recovered.id, current)
                val end = minOf(current + SOURCE_PAGE_BYTES, expected.size.toLong()).toInt()
                check(page.text == escapedSourceBytes(expected.copyOfRange(current.toInt(), end)))
                offset = page.nextOffset
            }
            val foreign = AccountIdFactory.of("00000000-0000-0000-0000-000000000002")
            check(payloads.info(foreign, recovered.id) == null)
            check(runCatching { payloads.page(foreign, recovered.id, 0) }.isFailure)
            check(runCatching { payloads.releaseAfterDestinationCache(recovered, "77") }.isFailure)
            check(payloads.info(accountId(), recovered.id) != null)
            stores.close()
        }
    }

    private const val CRASH_EXIT = 77

    private fun accountId() = AccountIdFactory.of("00000000-0000-0000-0000-000000000001")
    private fun sourceText() =
        "Subject: Fixture\r\nDate: Thu, 01 Jan 1970 00:00:42 +0000\r\n\r\n" + "b".repeat(SOURCE_PAGE_BYTES * 2 + 17)

    /** The message as the store reassembles it. */
    private fun bytes(): ByteArray = ByteArrayOutputStream().also {
        MimeMessage.parseMimeMessage(
            ByteArrayInputStream(sourceText().toByteArray()),
            false,
            silentEngineLogger,
        ).writeTo(it)
    }.toByteArray()

    private fun cleanup(directory: Path) {
        val owned = setOf("mail.sqlite", "mail.sqlite-journal", "mail.sqlite-wal", "mail.sqlite-shm")
        Files.list(directory).use { stream ->
            val paths = stream.toList()
            check(
                paths.all {
                    (it.fileName.toString() in owned && Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS)) ||
                        (
                            it.fileName.toString() == "thunderbird-store" &&
                                Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS)
                            )
                },
            )
            paths.forEach { check(it.toFile().deleteRecursively()) }
        }
        Files.delete(directory)
    }
}

internal fun requireMoveFixtureDirectory(parent: Path, directory: Path): Path {
    require(directory.isAbsolute && directory.normalize() == directory && directory.parent == parent)
    require(directory.fileName.toString().startsWith("move-runtime-"))
    require(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
    require(directory.toRealPath().parent == parent.toRealPath())
    return directory
}
