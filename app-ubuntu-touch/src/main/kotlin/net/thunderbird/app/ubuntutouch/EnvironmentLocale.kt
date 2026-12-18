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

private fun parsePosixLocale(value: String): Locale? {
    // "de_DE.UTF-8@euro" -> "de_DE"
    val name = value.trim().substringBefore('.').substringBefore('@')
    if (name.isEmpty() || name == "C" || name == "POSIX") return null
    val parts = name.split('_')
    val language = parts[0]
    if (!language.matches(Regex("[A-Za-z]{2,3}"))) return null
    val region = parts.getOrNull(1)?.takeIf { it.matches(Regex("[A-Za-z]{2}")) }.orEmpty()
    return Locale.of(language.lowercase(), region.uppercase())
}

internal fun applyEnvironmentLocale(variables: Map<String, String> = System.getenv()) {
    environmentLocale(variables)?.let(Locale::setDefault)
}
