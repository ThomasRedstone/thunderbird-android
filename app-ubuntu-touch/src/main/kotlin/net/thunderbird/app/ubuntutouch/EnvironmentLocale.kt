package net.thunderbird.app.ubuntutouch

import java.util.Locale

/**
 * The language the user chose on the phone, following gettext's precedence: LANGUAGE (a colon-separated priority
 * list) first, then LC_ALL, LC_MESSAGES and LANG. The JVM itself reads only LC_ALL/LC_MESSAGES/LANG, so a LANGUAGE
 * preference would otherwise be ignored. Returns null when the variables name no usable language.
 */
internal fun environmentLocale(variables: Map<String, String>): Locale? {
    val candidates = variables["LANGUAGE"].orEmpty().split(':') +
        listOf("LC_ALL", "LC_MESSAGES", "LANG").map { variables[it].orEmpty() }
    return candidates.firstNotNullOfOrNull(::parsePosixLocale)
}

/**
 * The locale for dates and times, following POSIX precedence: LC_ALL, then LC_TIME, then LANG. A phone set to
 * English messages with British dates (LC_TIME=en_GB) then shows "2 Mar" and 02/03/2026, as Android does for a
 * UK region. The JVM takes its format locale from LC_CTYPE, not LC_TIME, so this is read here. Returns null when
 * none of them names a usable locale.
 */
internal fun environmentFormatLocale(variables: Map<String, String>): Locale? =
    listOf("LC_ALL", "LC_TIME", "LANG").firstNotNullOfOrNull { variables[it]?.let(::parsePosixLocale) }

private fun parsePosixLocale(value: String): Locale? {
    // "de_DE.UTF-8@euro" -> "de_DE"
    val name = value.trim().substringBefore('.').substringBefore('@')
    val parts = name.split('_')
    val language = parts[0]
    val usable = name != "C" && name != "POSIX" && language.matches(Regex("[A-Za-z]{2,3}"))
    if (!usable) return null
    val region = parts.getOrNull(1)?.takeIf { it.matches(Regex("[A-Za-z]{2}")) }.orEmpty()
    return Locale.of(language.lowercase(), region.uppercase())
}

internal fun applyEnvironmentLocale(variables: Map<String, String> = System.getenv()) {
    environmentLocale(variables)?.let(Locale::setDefault)
    environmentFormatLocale(variables)?.let { Locale.setDefault(Locale.Category.FORMAT, it) }
}
