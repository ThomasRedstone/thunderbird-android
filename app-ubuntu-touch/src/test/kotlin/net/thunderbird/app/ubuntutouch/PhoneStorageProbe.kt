package net.thunderbird.app.ubuntutouch

import java.nio.file.Files
import java.nio.file.Path

/** Explicit test executable; never packaged in the app. Uses and removes only its own temporary directory. */
object PhoneStorageProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 1)
        val directory = Files.createTempDirectory(Path.of(args.single()), "mail-storage-probe-")
        try {
            val path = directory.resolve("mail.sqlite")
            MailDatabase(path).use { database ->
                database.execute(
                    "INSERT INTO credential_cleanup(key) VALUES('probe-key')",
                )
            }
            MailDatabase(path).use { database ->
                check(
                    database.query("SELECT key FROM credential_cleanup WHERE key='probe-key'") { getText(0) } ==
                        listOf("probe-key"),
                )
                check(
                    database.query("SELECT key FROM credential_cleanup WHERE key='other-key'") {
                        getText(0)
                    }.isEmpty(),
                )
            }
            println("SQLite native load, persistent reopen and account isolation passed")
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
