package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.common.domain.entity.Account
import app.k9mail.feature.account.common.domain.entity.SpecialFolderOption
import java.util.UUID
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.core.android.account.Identity

/**
 * Applies what Thunderbird's account setup wizard collected beyond the servers: the sender name and signature (the
 * account's first identity), how often to check mail, whether to notify, and the special folders the user chose.
 *
 * Each value goes to the store that Ubuntu Touch's own settings screens already read, so the wizard and the
 * settings agree. Nothing here talks to a server. The wizard's "messages to display" count has no Ubuntu Touch
 * counterpart yet and is not stored.
 */
internal class UtWizardOptions(
    private val sync: UtAccountSyncSettings,
    private val notifications: UtAccountNotificationSettings,
    private val identities: UtIdentityStore,
    private val roles: MailFolderRoleStore,
    private val sentCopies: SentCopyStore,
) {
    /** Blocking; IO callers only. [created] is the account just saved from [wizard]. */
    fun apply(wizard: Account, created: UtMailAccount) {
        val options = wizard.options
        sync.setIntervalMinutes(created.id, options.checkFrequencyInMinutes)
        notifications.setEnabled(created.id, options.showNotification)
        val signature = options.emailSignature?.takeIf { it.isNotBlank() }
        identities.save(
            created,
            listOf(
                StoredIdentity(
                    UUID.randomUUID().toString(),
                    Identity(
                        name = options.displayName.ifBlank { null },
                        email = created.address,
                        signature = signature,
                        signatureUse = signature != null,
                    ),
                ),
            ),
        )
        wizard.specialFolderSettings?.let { folders ->
            seed(created, MailFolderRole.ARCHIVE, folders.archiveSpecialFolderOption)
            seed(created, MailFolderRole.DRAFTS, folders.draftsSpecialFolderOption)
            seed(created, MailFolderRole.SPAM, folders.spamSpecialFolderOption)
            seed(created, MailFolderRole.TRASH, folders.trashSpecialFolderOption)
            folder(folders.sentSpecialFolderOption)?.let { sentCopies.seed(created.id, it) }
        }
    }

    private fun seed(account: UtMailAccount, role: MailFolderRole, option: SpecialFolderOption) {
        folder(option)?.let { roles.seed(account, role, it) }
    }

    /**
     * The user's own pick, or null to leave Thunderbird's automatic selection in charge. A folder the wizard found by
     * its special-use flag is the automatic selection already.
     */
    private fun folder(option: SpecialFolderOption): String? = when (option) {
        is SpecialFolderOption.Regular -> option.remoteFolder.serverId.serverId
        is SpecialFolderOption.Special -> option.remoteFolder.serverId.serverId.takeUnless { option.isAutomatic }
        is SpecialFolderOption.None -> NO_FOLDER.takeUnless { option.isAutomatic }
    }
}
