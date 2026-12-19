package net.thunderbird.app.ubuntutouch

import java.util.Properties

/** What the click says about itself: its name, its version and the licence text it ships with. */
internal data class UtAboutInfo(val clickName: String, val version: String, val licenceFirstLine: String) {
    companion object {
        private const val PROPERTIES = "/ut-about.properties"
        private const val LICENCE = "/UPSTREAM-LICENSE"

        fun load(): UtAboutInfo {
            val properties = Properties()
            UtAboutInfo::class.java.getResourceAsStream(PROPERTIES)?.use { properties.load(it) }
            val licence = UtAboutInfo::class.java.getResourceAsStream(LICENCE)?.use { stream ->
                stream.bufferedReader().lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            }
            return UtAboutInfo(
                clickName = properties.getProperty("click", UNKNOWN),
                version = properties.getProperty("version", UNKNOWN),
                licenceFirstLine = licence ?: UNKNOWN,
            )
        }

        private const val UNKNOWN = "unknown"
    }
}
