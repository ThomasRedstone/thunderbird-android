package net.thunderbird.app.ubuntutouch

import java.io.File
import java.io.IOException

/**
 * Whether the system asks for a dark theme, or null when it does not say.
 *
 * Thunderbird's default is to follow the system theme for the app, and the message view follows the app
 * (AppTheme.FOLLOW_SYSTEM, SubTheme.USE_GLOBAL). On Ubuntu Touch the system theme is the one picked in
 * System Settings, stored where every Lomiri UI Toolkit app reads it. MAIL_THEME=dark or light overrides it,
 * for testing on a PC.
 */
internal fun systemPrefersDark(
    isUbuntuTouch: Boolean,
    environment: Map<String, String> = System.getenv(),
    home: File = File(System.getProperty("user.home")),
): Boolean? = when (environment["MAIL_THEME"]) {
    "dark" -> true
    "light" -> false
    else -> if (isUbuntuTouch) lomiriPrefersDark(home) else null
}

/** Reads `theme=` from Lomiri UI Toolkit's theme.ini, such as `Lomiri.Components.Themes.SuruDark`. */
internal fun lomiriPrefersDark(home: File): Boolean? {
    val ini = File(home, ".config/lomiri-ui-toolkit/theme.ini")
    val theme = try {
        ini.takeIf { it.isFile }?.useLines { lines ->
            lines.map { it.trim() }.firstOrNull { it.startsWith("theme=") }?.substringAfter('=')?.trim()
        }
    } catch (_: IOException) {
        null
    } ?: return null
    return theme.substringAfterLast('.').endsWith("Dark")
}
