package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.AccountPasswords
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.avatar.Avatar
import net.thunderbird.feature.account.avatar.DefaultAvatarMonogramCreator
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UtSettingsStorageTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun `theme defaults to follow system and survives a restart`() {
        val path = directory.root.toPath().resolve("general-settings")
        assertThat(UtGeneralPreferences(path).theme.value).isEqualTo(AppTheme.FOLLOW_SYSTEM)

        UtGeneralPreferences(path).setTheme(AppTheme.DARK)

        assertThat(UtGeneralPreferences(path).theme.value).isEqualTo(AppTheme.DARK)
    }

    @Test
    fun `lock screen visibility defaults to message count and is stored beside the theme`() {
        val path = directory.root.toPath().resolve("general-settings")
        assertThat(UtGeneralPreferences(path).lockScreenNotificationVisibility.value)
            .isEqualTo(LockScreenNotificationVisibility.MESSAGE_COUNT)

        UtGeneralPreferences(path).setLockScreenNotificationVisibility(LockScreenNotificationVisibility.NOTHING)
        UtGeneralPreferences(path).setTheme(AppTheme.DARK)

        val reopened = UtGeneralPreferences(path)
        assertThat(reopened.lockScreenNotificationVisibility.value).isEqualTo(LockScreenNotificationVisibility.NOTHING)
        assertThat(reopened.theme.value).isEqualTo(AppTheme.DARK)
    }

    @Test
    fun `the Thunderbird sync engine is on by default and can be turned back off`() {
        val path = directory.root.toPath().resolve("general-settings")
        assertThat(UtGeneralPreferences(path).sharedSync.value).isTrue()

        UtGeneralPreferences(path).setSharedSync(false)
        UtGeneralPreferences(path).setTheme(AppTheme.DARK)

        val reopened = UtGeneralPreferences(path)
        assertThat(reopened.sharedSync.value).isFalse()
        assertThat(reopened.theme.value).isEqualTo(AppTheme.DARK)
    }

    @Test
    fun `profile name and avatar are stored while colour falls back to the palette`() = runBlocking {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val manager = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val id = AccountIdFactory.create()
            manager.createWithPasswords(
                UtMailAccount(
                    id,
                    "Work",
                    "work@example.invalid",
                    server("imap", 993),
                    server("smtp", 465),
                    UUID.randomUUID().toString(),
                ),
                AccountPasswords("incoming", "outgoing"),
            )
            val repository = UtAccountProfileRepository(manager, database, DefaultAvatarMonogramCreator())

            val initial = repository.getById(id).first()!!
            assertThat(initial.name).isEqualTo("Work")
            assertThat(initial.avatar).isInstanceOf(Avatar.Monogram::class)
            assertThat(initial.color in UT_ACCOUNT_COLORS).isEqualTo(true)

            repository.update(
                initial.copy(name = "Office", color = 0xFF112233.toInt(), avatar = Avatar.Icon(id, "star")),
            )

            val updated = repository.getById(id).first()!!
            assertThat(updated.name).isEqualTo("Office")
            assertThat(manager.findById(id)!!.displayName).isEqualTo("Office")
            assertThat(updated.color).isEqualTo(0xFF112233.toInt())
            assertThat(updated.avatar).isEqualTo(Avatar.Icon(id, "star"))
        }
    }

    private fun server(type: String, port: Int) = ServerSettings(
        type,
        "$type.example.invalid",
        port,
        ConnectionSecurity.SSL_TLS_REQUIRED,
        AuthType.PLAIN,
        "user",
        null,
        null,
    )
}
