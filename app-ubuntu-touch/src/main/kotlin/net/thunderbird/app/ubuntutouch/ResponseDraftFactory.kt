package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.K9MailLib
import com.fsck.k9.mail.Message
import com.fsck.k9.message.DraftIdentityHeader
import com.fsck.k9.message.IdentityField
import com.fsck.k9.message.IdentityHeaderParser
import com.fsck.k9.message.html.HtmlConverter
import java.nio.file.Files
import net.thunderbird.app.ubuntutouch.settings.UtAccountLegacySettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.components.core.logging.DefaultLogger
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.ToggleableLogger
import net.thunderbird.components.core.logging.console.ConsoleLogSink
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.LegacyMessageIdFactory
import net.thunderbird.feature.mail.message.composer.response.DraftContent
import net.thunderbird.feature.mail.message.composer.response.DraftContentReader
import net.thunderbird.feature.mail.message.composer.response.IdentityHelper
import net.thunderbird.feature.mail.message.composer.response.QuoteDateFormatter
import net.thunderbird.feature.mail.message.composer.response.ReplyThreading
import net.thunderbird.feature.mail.message.composer.response.ReplyToParser
import net.thunderbird.feature.mail.message.composer.response.ResponseSubject
import net.thunderbird.feature.mail.message.composer.response.TextQuoteCreator

/** The header holds the user's own names, so the parser's debug log stays off. */
private val silentLogger: Logger = object : Logger by ToggleableLogger(DefaultLogger(sink = ConsoleLogSink()), false) {}

/** [EDIT_DRAFT] reopens a message of the Drafts folder, as Thunderbird's EDIT_DRAFT action does. */
internal enum class ResponseMode { REPLY, REPLY_ALL, FORWARD, EDIT_DRAFT, EDIT_AS_NEW }

internal data class ResponseSeed(
    val to: String = "",
    val cc: String = "",
    val bcc: String = "",
    val subject: String = "",
    val body: String = "",
    val inReplyTo: String = "",
    val references: String = "",
) {
    override fun toString(): String = "ResponseSeed(redacted)"
}

/** Creates a saved local draft only, using the shared Thunderbird response code. */
internal class ResponseDraftFactory(
    private val database: MailDatabase,
    private val stores: UtMessageStoreProvider,
    /** When set, a forward carries the original's attachments (Thunderbird's inline forward), read from the cache. */
    private val attachments: CachedAttachmentStore? = null,
    /** Thunderbird's privacy settings; hiding the time zone writes the reply header's date in UTC. */
    private val privacy: () -> UtPrivacySettings = { UtPrivacySettings() },
    /** Thunderbird's sanitizer for the original's HTML; without it a reply quotes the text only. */
    private val bodyHtml: MessageBodyHtml? = null,
) {
    /** The account's own quote style, prefix and reply-after-quote, as the settings screens saved them. */
    private val settings by lazy { UtAccountLegacySettings(database, UtAccountSyncSettings(database)) }

    /**
     * Replies and forwards go out from the identity the original was sent to (Thunderbird's
     * `setIdentityFromMessage`), otherwise from the default one.
     */
    fun create(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        val accounts = AccountSettingsStorage(database).all()
        val owner = accounts.firstOrNull { it.id == account } ?: error("Account absent")
        val store = UtIdentityStore(database)
        val identities = store.list(owner)
        val (seed, picked, quotedHtml) = stores.withStoredMessage(account, folder, uid) { message ->
            check(isStoredMessageComplete(message)) { "Download the complete message first" }
            val html = bodyHtml?.htmlForQuote(message)
            // An HTML-only original is quoted as text the way Thunderbird converts it.
            val text = plainTextBody(message) ?: html?.let { HtmlConverter.htmlToText(it) }
            checkNotNull(text) { "A plain-text body is required" }
            val ids = identities.map { it.identity }
            Triple(
                seed(message, text, accounts, account, mode, ids, settings::apply),
                identityFor(message, owner, accounts, identities),
                html?.let {
                    val legacy = settings.apply(accounts.first { a -> a.id == account }.toLegacyAccount(accounts, ids))
                    val formatter = QuoteDateFormatter(UtGeneralSettingsManager(privacy()))
                    QuotedHtml.quote(message, it, text, legacy, mode == ResponseMode.FORWARD, formatter, silentLogger)
                },
            )
        }
        val outgoing = OutgoingMailStore(database)
        val draft = outgoing.create(account, seed)
        picked?.let { store.pick(draft.id, it) }
        quotedHtml?.let { OutgoingDraftExtras(database).putQuotedHtml(draft.id, it) }
        if (mode ==
            ResponseMode.FORWARD
        ) {
            attachments?.let { forwardAttachments(it, outgoing, account, folder, uid, draft.id) }
        }
        return draft.id
    }

    /**
     * Thunderbird's EDIT_DRAFT for a message of the Drafts folder: a new edit buffer from the saved recipients,
     * subject and body, from the identity the `X-K9mail-Identity` header names. Returns the buffer and the stored
     * message it stands for, so the next save replaces that message. A message that already has a buffer ([bufferFor])
     * reopens that one.
     */
    fun openDraft(
        account: AccountId,
        folder: String,
        uid: String,
        bufferFor: (Long) -> String?,
    ): Pair<String, Long> {
        val stored = messageId(account, folder, uid)
        bufferFor(stored)?.let { return it to stored }
        return reopen(account, folder, uid) to stored
    }

    /**
     * Thunderbird's EDIT_AS_NEW: the message's recipients, subject, body, attachments and identity in a new draft that
     * is linked to nothing, so saving or sending it leaves the original where it is.
     */
    fun editAsNew(account: AccountId, folder: String, uid: String): String = reopen(account, folder, uid)

    private fun reopen(account: AccountId, folder: String, uid: String): String {
        val accounts = AccountSettingsStorage(database).all()
        val owner = accounts.firstOrNull { it.id == account } ?: error("Account absent")
        val store = UtIdentityStore(database)
        val identities = store.list(owner)
        val reopened = stores.withStoredMessage(account, folder, uid) { message ->
            check(isStoredMessageComplete(message)) { "Download the complete message first" }
            val content = DraftContentReader(engineMessageExtractor, silentLogger)
                .read(message, OutgoingMailStore.MAX_ATTACHMENT_BYTES)
            val header = identityHeader(message)
            ReopenedDraft(
                draftSeed(message, content.text),
                draftIdentity(message, identities),
                header,
                content,
                readReceipt = message.getHeader("Disposition-Notification-To").isNotEmpty(),
            )
        }
        val outgoing = OutgoingMailStore(database)
        val draft = outgoing.create(account, reopened.seed)
        try {
            reopened.identity?.let { store.pick(draft.id, it) }
            // Thunderbird's AttachmentPresenter.processDraftMessage: every file comes back, none is dropped silently.
            reopened.content.attachments.forEach { outgoing.restoreAttachment(account, draft.id, it) }
            OutgoingDraftExtras(database).put(draft.id, reopened.extras())
            // Thunderbird's processDraftMessage: a draft that asked for a receipt still does.
            if (reopened.readReceipt) outgoing.setReadReceipt(draft.id, true)
        } catch (@Suppress("TooGenericExceptionCaught") failure: Exception) {
            outgoing.delete(account, draft.id)
            throw failure
        }
        return draft.id
    }

    /** The seed, picked identity, header and body parts a draft message was read into. */
    private class ReopenedDraft(
        val seed: ResponseSeed,
        val identity: StoredIdentity?,
        val header: DraftIdentityHeader,
        val content: DraftContent,
        val readReceipt: Boolean = false,
    ) {
        /** What the composer cannot show but must send back: the HTML part and the header's quote and signature. */
        fun extras() = DraftExtras(
            html = content.html,
            textAtOpen = seed.body,
            quoteStyle = header.quoteStyle,
            signature = header.signature,
            signatureIsHtml = header.signatureIsHtml,
            quotedTextMode = header.quotedTextMode,
        )
    }

    private fun identityHeader(message: Message): DraftIdentityHeader =
        DraftIdentityHeader.parse(message.getHeader(K9MailLib.IDENTITY_HEADER).firstOrNull(), silentLogger)

    private fun messageId(account: AccountId, folder: String, uid: String): Long {
        val store = stores.get(account)
        val folderId = checkNotNull(store.getFolderId(folder)) { "Folder absent from store" }
        return store.getMessages(
            "folder_id = ? AND messages.uid = ?",
            arrayOf(LegacyFolderIdFactory.toLegacyId(folderId).toString(), uid),
            "messages.id",
        ) {
            LegacyMessageIdFactory.toLegacyId(it.id)
        }.single()
    }

    internal fun draftSeed(message: Message, text: String): ResponseSeed {
        fun recipients(type: Message.RecipientType) = message.getRecipients(type).orEmpty()
            .joinToString(", ") { it.toEncodedString() }
        return ResponseSeed(
            to = recipients(Message.RecipientType.TO),
            cc = recipients(Message.RecipientType.CC),
            bcc = recipients(Message.RecipientType.BCC),
            subject = message.subject.orEmpty().replace(Regex("[\\r\\n]+"), " "),
            body = text.replace("\r\n", "\n"),
            inReplyTo = message.getHeader("In-Reply-To").firstOrNull().orEmpty(),
            references = message.getHeader("References").firstOrNull().orEmpty().replace(Regex("\\s+"), " "),
        )
    }

    /** The identity the draft header names, found as `MessageCompose.processDraftMessage` finds it. */
    internal fun draftIdentity(message: Message, identities: List<StoredIdentity>): StoredIdentity? {
        val header = message.getHeader(K9MailLib.IDENTITY_HEADER).firstOrNull()
        val fields = IdentityHeaderParser.parse(header, silentLogger)
        val email = fields[IdentityField.EMAIL] ?: return null
        val sameAddress = identities.filter { it.identity.email.equals(email, ignoreCase = true) }
        return sameAddress.firstOrNull { it.identity.name == fields[IdentityField.NAME] } ?: sameAddress.firstOrNull()
    }

    /**
     * Copies each cached attachment of the original onto the forward draft. One that cannot be read, is empty or does
     * not fit the draft's limits is left out, as Thunderbird leaves out attachments it has not downloaded.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun forwardAttachments(
        cache: CachedAttachmentStore,
        outgoing: OutgoingMailStore,
        account: AccountId,
        folder: String,
        uid: String,
        draft: String,
    ) {
        val listed = try {
            cache.list(account, folder, uid)
        } catch (_: Exception) {
            return
        }
        listed.forEach { item ->
            try {
                cache.prepare(account, folder, uid, item.reference).use { prepared ->
                    outgoing.attach(
                        account,
                        draft,
                        prepared.displayName,
                        prepared.mimeType,
                        Files.readAllBytes(prepared.file),
                    )
                }
            } catch (_: Exception) {
                // Left out; the user can attach it again.
            }
        }
    }

    internal fun identityFor(
        message: Message,
        owner: UtMailAccount,
        accounts: List<UtMailAccount>,
        identities: List<StoredIdentity>,
    ): StoredIdentity? {
        val legacy = owner.toLegacyAccount(accounts, identities.map { it.identity })
        val target = IdentityHelper.getIdentityToSwitchTo(legacy, message) ?: return null
        return identities.firstOrNull { it.identity == target }
    }

    internal fun seed(
        message: Message,
        text: String,
        accounts: List<UtMailAccount>,
        account: AccountId,
        mode: ResponseMode,
        identities: List<Identity>? = null,
        /** Applies the account's stored settings to the account the shared quote code reads. */
        withSettings: (LegacyAccount) -> LegacyAccount = { it },
    ): ResponseSeed {
        val legacy = withSettings(accounts.first { it.id == account }.toLegacyAccount(accounts, identities))
        val subject = message.subject.orEmpty().replace(Regex("[\\r\\n]+"), " ")
        val quote = TextQuoteCreator(QuoteDateFormatter(UtGeneralSettingsManager(privacy())), UtQuoteResources)
        fun quoted(style: QuoteStyle) = quote.quoteOriginalTextMessage(message, text, style, legacy.quotePrefix ?: "> ")
            .replace("\r\n", "\n")
        if (mode == ResponseMode.FORWARD) {
            val threading = ReplyThreading.forForward(message)
            return ResponseSeed(
                subject = ResponseSubject.forward(subject),
                body = "\n" + quoted(QuoteStyle.HEADER),
                inReplyTo = threading?.inReplyTo.orEmpty(),
                references = threading?.references.orEmpty(),
            )
        }
        val parser = ReplyToParser(utListPostAddresses)
        val addresses = if (mode == ResponseMode.REPLY_ALL) {
            parser.getRecipientsToReplyAllTo(message, legacy)
        } else {
            parser.getRecipientsToReplyTo(message, legacy)
        }
        val threading = ReplyThreading.forReply(message)
        // Thunderbird replies after the quote only with the prefix style (MessageBuilder.buildText).
        val replyAfterQuote = legacy.quoteStyle == QuoteStyle.PREFIX && legacy.isReplyAfterQuote
        val quotedText = quoted(legacy.quoteStyle)
        return ResponseSeed(
            to = addresses.to.joinToString(", ") { it.toEncodedString() },
            cc = addresses.cc.joinToString(", ") { it.toEncodedString() },
            subject = ResponseSubject.reply(subject),
            body = if (replyAfterQuote) quotedText.trimEnd('\n') + "\n\n" else "\n\n" + quotedText,
            inReplyTo = threading?.inReplyTo.orEmpty(),
            references = threading?.references.orEmpty(),
        )
    }
}
