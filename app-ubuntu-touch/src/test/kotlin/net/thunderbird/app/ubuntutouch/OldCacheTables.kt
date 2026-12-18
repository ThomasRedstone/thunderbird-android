package net.thunderbird.app.ubuntutouch

/** Which of the older cache's tables still exist; every upgrade to version 21 drops all of them. */
internal fun MailDatabase.oldCacheTables(): List<String> = query(
    "SELECT name FROM sqlite_master WHERE type='table' AND name IN ('folders','messages','flags','metadata')",
) { getText(0) }
