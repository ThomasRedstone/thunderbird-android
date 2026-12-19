package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.store.imap.ImapClientInfo
import com.fsck.k9.mail.store.imap.ImapStoreConfig

/** The IMAP store settings for the one-off connection that reads a folder's live UIDVALIDITY. */
internal object PreviewImapConfig : ImapStoreConfig {
    override val logLabel = "UbuntuTouchMail"
    override fun isSubscribedFoldersOnly(): Boolean = false
    override fun isExpungeImmediately(): Boolean = false
    override fun clientInfo(): ImapClientInfo = ImapClientInfo("Mail preview", "0.1")
}
