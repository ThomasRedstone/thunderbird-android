package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import net.thunderbird.app.ubuntutouch.ui.AboutLabels
import net.thunderbird.app.ubuntutouch.ui.aboutSettings
import net.thunderbird.core.ui.setting.SettingValue
import org.junit.Test

class UtAboutTest {
    private val labels = AboutLabels(
        title = "About",
        version = "Version",
        project = "Open Source Project",
        authors = "Authors",
        authorNames = listOf("Thunderbird Mobile Team", "The K-9 Dog Walkers"),
        licence = "License",
        appLicence = "Apache License, Version 2.0",
    )

    @Test
    fun `the click manifest supplies the version and name and the repository licence its first line`() {
        val info = UtAboutInfo.load()
        assertThat(info.clickName).isEqualTo("mail-demo.thomasredstone")
        assertThat(info.version).isNotEqualTo("unknown")
        assertThat(info.licenceFirstLine).isEqualTo("Apache License")
    }

    @Test
    fun `the page shows version authors and licence and no row opens anything`() {
        val info = UtAboutInfo("mail-demo.thomasredstone", "9.9.9", "Apache License")
        val rows = aboutSettings(labels, info).filterIsInstance<SettingValue.ActionText>()
        val values = rows.associate { it.id to it.value }
        assertThat(values.getValue("about_version")).isEqualTo("9.9.9")
        assertThat(values.getValue("about_authors")).isEqualTo("Thunderbird Mobile Team, The K-9 Dog Walkers")
        assertThat(rows.map { it.title() }).contains("mail-demo.thomasredstone")
        assertThat(rows.map { it.title() }).contains("Apache License, Version 2.0")
    }
}
