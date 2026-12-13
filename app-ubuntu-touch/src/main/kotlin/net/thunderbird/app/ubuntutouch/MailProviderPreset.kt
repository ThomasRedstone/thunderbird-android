package net.thunderbird.app.ubuntutouch

/**
 * Server settings for providers that accept an app password over plain IMAP/SMTP login.
 *
 * Outlook and Microsoft 365 are absent on purpose: they no longer accept basic authentication.
 */
internal enum class MailProviderPreset(
    val label: String,
    val imapHost: String,
    val smtpHost: String,
    val appPasswordHint: String,
    val imapPort: Int = 993,
    val smtpPort: Int = 465,
) {
    GMAIL(
        "Gmail",
        "imap.gmail.com",
        "smtp.gmail.com",
        "Gmail needs an app password: turn on 2-Step Verification, then create one at " +
            "myaccount.google.com/apppasswords.",
    ),
    ZOHO_COM(
        "Zoho (zoho.com)",
        "imap.zoho.com",
        "smtp.zoho.com",
        "Zoho needs an app password if two-factor sign-in is on: accounts.zoho.com > Security > App Passwords.",
    ),
    ZOHO_EU(
        "Zoho (zoho.eu)",
        "imap.zoho.eu",
        "smtp.zoho.eu",
        "Zoho needs an app password if two-factor sign-in is on: accounts.zoho.eu > Security > App Passwords.",
    ),
}

private val presetHosts = MailProviderPreset.entries.flatMap { listOf(it.imapHost, it.smtpHost) }.toSet()

/**
 * Preset providers display app passwords in spaced groups ("abcd efgh ijkl mnop") that are pasted as shown,
 * while the password itself never contains whitespace.
 */
internal fun appPasswordFor(host: String, entered: String): String =
    if (host.trim().lowercase() in presetHosts) entered.filterNot(Char::isWhitespace) else entered
