package com.fsck.k9.notification

import net.thunderbird.core.android.common.contact.ContactRepository
import app.k9mail.legacy.di.DI
import com.fsck.k9.mail.K9MailLib
import com.fsck.k9.mail.Message
import com.fsck.k9.mailstore.SyncLocalFolder
import com.fsck.k9.mailstore.SyncLocalMessage
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.common.mail.toEmailAddressOrNull
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.feature.account.AccountId

private const val TAG = "K9NotificationStrategy"

class K9NotificationStrategy(
    private val contactRepository: ContactRepository,
    private val generalSettingsManager: GeneralSettingsManager,
    private val accountManager: LegacyAccountManager,
    private val logger: Logger,
) : NotificationStrategy {

    private val rules = NewMailNotificationRules(logger)

    @OptIn(ExperimentalTime::class)
    @Suppress("ReturnCount")
    override fun shouldNotifyForMessage(
        accountId: AccountId,
        localFolder: SyncLocalFolder,
        message: SyncLocalMessage,
        isOldMessage: Boolean,
    ): Boolean {
        val account = accountManager.findById(accountId) ?: return false

        val notification = generalSettingsManager.getConfig().notification
        if (isSuppressedByQuietTime(
                isQuietTimeEnabled = notification.isQuietTimeEnabled,
                isNotificationDuringQuietTimeEnabled = notification.isNotificationDuringQuietTimeEnabled,
                quietTimeStarts = notification.quietTimeStarts,
                quietTimeEnds = notification.quietTimeEnds,
                clock = DI.get<Clock>(),
            )
        ) {
            logger.verbose(tag = TAG) { "No notification: Quiet time is active" }
            return false
        }

        return rules.shouldNotify(
            NewMailAccountRules(
                isNotifyNewMail = account.isNotifyNewMail,
                isNotifySelfNewMail = account.isNotifySelfNewMail,
                isNotifyContactsMailOnly = account.isNotifyContactsMailOnly,
                isIgnoreChatMessages = account.isIgnoreChatMessages,
            ),
            NewMailCandidate(
                isFolderVisible = localFolder.isVisible,
                isFolderNotificationsEnabled = localFolder.isNotificationsEnabled,
                isOld = isOldMessage,
                isSeen = message.isSet(Flag.SEEN),
                isChatMessage = message.isChatMessage,
                isFromOwnIdentity = account.isAnIdentity(message.from),
                isFromKnownContact = {
                    contactRepository.hasAnyContactFor(
                        message.from.asList().mapNotNull { it.address.toEmailAddressOrNull() },
                    )
                },
            ),
        )
    }

    private val Message.isChatMessage: Boolean
        get() = getHeader(K9MailLib.CHAT_HEADER).isNotEmpty()
}
