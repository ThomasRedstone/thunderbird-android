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
                    "INSERT INTO folders(account,server_id,name,type) VALUES('probe-account','INBOX','Inbox','INBOX')",
                )
            }
            MailDatabase(path).use { database ->
                check(
                    database.query("SELECT server_id FROM folders WHERE account='probe-account'") { getText(0) } ==
                        listOf("INBOX"),
                )
                check(
                    database.query("SELECT server_id FROM folders WHERE account='other-account'") {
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
