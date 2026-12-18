package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import java.nio.file.Files
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class UtAccountPushContentSettingsTest {
    private val first = AccountIdFactory.create()
    private val second = AccountIdFactory.create()

    @Test
    fun pushContentChoiceDefaultsToOffAndSurvivesReopeningTheDatabase() {
        val path = Files.createTempDirectory("push-content").resolve("mail.sqlite")
        try {
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.showsPushContent(first)).isFalse()
                assertThat(settings.pushContentChoices()).isEmpty()
                settings.setShowsPushContent(first, true)
                settings.setShowsPushContent(second, true)
                settings.setShowsPushContent(second, false)
            }
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.showsPushContent(first)).isTrue()
                assertThat(settings.showsPushContent(second)).isFalse()
                assertThat(settings.pushContentChoices())
                    .isEqualTo(mapOf(first.toString() to true, second.toString() to false))
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-wal"))
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-shm"))
            Files.deleteIfExists(path.parent)
        }
    }
}
