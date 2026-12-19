package net.thunderbird.app.ubuntutouch.settings

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.backend.api.FolderInfo
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.app.ubuntutouch.AccountSettingsStorage
import net.thunderbird.app.ubuntutouch.FakeCredentialStore
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailFolderRoleStore
import net.thunderbird.app.ubuntutouch.SentCopyStore
import net.thunderbird.app.ubuntutouch.StoreDrawerFolderCounts
import net.thunderbird.app.ubuntutouch.StoreFixtureRegistry
import net.thunderbird.app.ubuntutouch.StoreMailReads
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.app.ubuntutouch.UtMessageStoreProvider
import net.thunderbird.app.ubuntutouch.foldersInDisplayOrder
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderDisplayFlags
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderRoleState
import net.thunderbird.feature.account.settings.impl.ui.folders.SpecialFolderRolesSetting
import net.thunderbird.feature.mail.folder.FolderType
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.fsck.k9.mail.FolderType as RemoteFolderType

class UtFolderSettingsTest {
    @get:Rule val directory = TemporaryFolder()
    private val registry = StoreFixtureRegistry { directory.root }

    @After
    fun closeStores() = registry.close()

    private class Rig(
        val settings: UtFolderSettings,
        val sent: SentCopyStore,
        val roles: MailFolderRoleStore,
        val drawer: StoreDrawerFolderCounts,
        val stores: UtMessageStoreProvider,
    )

    private fun fixture(work: (MailDatabase, UtMailAccount, Rig) -> Unit) {
        MailDatabase(directory.root.toPath().resolve("mail.sqlite")).use { database ->
            val server = ServerSettings(
                "imap",
                "localhost",
                993,
                ConnectionSecurity.SSL_TLS_REQUIRED,
                AuthType.PLAIN,
                "fixture",
                null,
                null,
            )
            val account = UtMailAccount(
                AccountIdFactory.create(),
                "Fixture",
                "fixture@example.invalid",
                server,
                server.copy(type = "smtp", port = 465),
                "fixture-key",
            )
            AccountSettingsStorage(database).insert(account)
            val seeds = registry.of(database)
            seeds.createFolders(
                account.id,
                FolderInfo("INBOX", "Inbox", RemoteFolderType.INBOX),
                FolderInfo("Archive", "Archive", RemoteFolderType.ARCHIVE),
                FolderInfo("Sent", "Sent", RemoteFolderType.SENT),
                FolderInfo("Trash", "Trash", RemoteFolderType.TRASH),
                FolderInfo("Junk", "Junk", RemoteFolderType.SPAM),
                FolderInfo("Notes", "Notes", RemoteFolderType.REGULAR),
            )
            val accounts = UtAccountManager(AccountSettingsStorage(database), FakeCredentialStore())
            val roles = MailFolderRoleStore(database, seeds.stores)
            val sent = SentCopyStore(database, seeds.stores)
            val owner = checkNotNull(accounts.findById(account.id))
            work(
                database,
                owner,
                Rig(
                    UtFolderSettings(accounts, roles, sent, seeds.stores),
                    sent,
                    roles,
                    StoreDrawerFolderCounts(seeds.stores),
                    seeds.stores,
                ),
            )
        }
    }

    @Test
    fun `without a choice every role follows Thunderbird's automatic selection`() = fixture { _, account, rig ->
        val states = rig.settings.roleStates(account.id)

        assertThat(states[FolderType.ARCHIVE]).isEqualTo(FolderRoleState(null, "Archive"))
        assertThat(states[FolderType.SENT]).isEqualTo(FolderRoleState(null, "Sent"))
        assertThat(states[FolderType.TRASH]).isEqualTo(FolderRoleState(null, "Trash"))
        assertThat(states[FolderType.SPAM]).isEqualTo(FolderRoleState(null, "Junk"))
        assertThat(states[FolderType.DRAFTS]).isEqualTo(FolderRoleState(null, null))
    }

    @Test
    fun `a chosen role is the one the move and sent copy code read`() = fixture { _, account, rig ->
        rig.settings.setRole(account.id, FolderType.ARCHIVE, "Notes")
        rig.settings.setRole(account.id, FolderType.TRASH, "Junk")
        rig.settings.setRole(account.id, FolderType.SENT, "Notes")
        rig.settings.setRole(account.id, FolderType.DRAFTS, "Notes")

        assertThat(rig.roles.read(account)[MailFolderRole.ARCHIVE]).isEqualTo("Notes")
        assertThat(rig.roles.read(account)[MailFolderRole.TRASH]).isEqualTo("Junk")
        assertThat(rig.sent.target(account.id)).isEqualTo("Notes")
        assertThat(rig.settings.roleStates(account.id)[FolderType.DRAFTS]).isEqualTo(FolderRoleState("Notes", null))
    }

    @Test
    fun `none keeps a role empty even though a folder would be selected automatically`() = fixture { _, account, rig ->
        rig.settings.setRole(account.id, FolderType.ARCHIVE, SpecialFolderRolesSetting.NONE)
        rig.settings.setRole(account.id, FolderType.SENT, SpecialFolderRolesSetting.NONE)

        assertThat(rig.roles.read(account)[MailFolderRole.ARCHIVE]).isNull()
        assertThat(rig.sent.target(account.id)).isNull()
        assertThat(rig.settings.roleStates(account.id)[FolderType.ARCHIVE])
            .isEqualTo(FolderRoleState(SpecialFolderRolesSetting.NONE, "Archive"))
    }

    @Test
    fun `choosing automatic again restores the selection`() = fixture { _, account, rig ->
        rig.settings.setRole(account.id, FolderType.ARCHIVE, "Notes")
        rig.settings.setRole(account.id, FolderType.SENT, SpecialFolderRolesSetting.NONE)
        rig.settings.setRole(account.id, FolderType.ARCHIVE, null)
        rig.settings.setRole(account.id, FolderType.SENT, null)

        assertThat(rig.roles.read(account)[MailFolderRole.ARCHIVE])
            .isEqualTo("Archive")
        assertThat(rig.sent.target(account.id)).isEqualTo("Sent")
        assertThat(rig.settings.roleStates(account.id)[FolderType.SENT]).isEqualTo(FolderRoleState(null, "Sent"))
    }

    @Test
    fun `folder flags are stored and a hidden folder leaves the drawer`() = fixture { _, account, rig ->
        val shown = FolderDisplayFlags(isInTopGroup = false, isVisible = true, isSyncEnabled = false)
        val hidden = FolderDisplayFlags(isInTopGroup = true, isVisible = false, isSyncEnabled = true)
        assertThat(rig.settings.flags(account.id)["Notes"]).isEqualTo(shown)
        assertThat(rig.drawer.folders(account.id).filterNot { it.hidden }.map { it.folder.id }).contains("Notes")

        rig.settings.setFlags(account.id, "Notes", hidden)

        assertThat(rig.settings.flags(account.id)["Notes"]).isEqualTo(hidden)
        assertThat(rig.drawer.folders(account.id).filterNot { it.hidden }.map { it.folder.id }).doesNotContain("Notes")
        assertThat(rig.settings.folders(account.id).map { it.id }).contains("Notes")
    }

    @Test
    fun `a folder hidden in the settings is marked hidden for the move picker`() = fixture { _, account, rig ->
        val reads = StoreMailReads(rig.stores)
        assertThat(reads.hiddenFolders(account.id)).isEmpty()
        assertThat(rig.stores.foldersInDisplayOrder(account.id, markHidden = true).map { it.second.hidden })
            .doesNotContain(true)

        rig.settings.setFlags(account.id, "Notes", FolderDisplayFlags(false, isVisible = false, isSyncEnabled = true))

        assertThat(reads.hiddenFolders(account.id)).isEqualTo(setOf("Notes"))
        val marked = rig.stores.foldersInDisplayOrder(account.id, markHidden = true).map { it.second }
        assertThat(marked.single { it.hidden }.id).isEqualTo("Notes")
        assertThat(marked.map { it.id }).contains("Notes")
        // Callers that do not ask for the mark (the drawer, the store reads) see plain folders.
        assertThat(rig.stores.foldersInDisplayOrder(account.id).none { it.second.hidden }).isEqualTo(true)
    }
}
