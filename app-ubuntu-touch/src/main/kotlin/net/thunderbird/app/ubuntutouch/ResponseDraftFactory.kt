package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import java.nio.file.Files
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.composer.response.IdentityHelper
import net.thunderbird.feature.mail.message.composer.response.QuoteDateFormatter
import net.thunderbird.feature.mail.message.composer.response.ReplyThreading
import net.thunderbird.feature.mail.message.composer.response.ReplyToParser
import net.thunderbird.feature.mail.message.composer.response.ResponseSubject
import net.thunderbird.feature.mail.message.composer.response.TextQuoteCreator

internal enum class ResponseMode { REPLY, REPLY_ALL, FORWARD }

internal data class ResponseSeed(
    val to: String = "",
    val cc: String = "",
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
) {
    /**
     * Replies and forwards go out from the identity the original was sent to (Thunderbird's
     * `setIdentityFromMessage`), otherwise from the default one.
     */
    fun create(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        val accounts = AccountSettingsStorage(database).all()
        val owner = accounts.firstOrNull { it.id == account } ?: error("Account absent")
        val store = UtIdentityStore(database)
        val identities = store.list(owner)
        val (seed, picked) = stores.withStoredMessage(account, folder, uid) { message ->
            check(isStoredMessageComplete(message)) { "Download the complete message first" }
            val text = checkNotNull(plainTextBody(message)) { "A plain-text body is required" }
            seed(message, text, accounts, account, mode, identities.map { it.identity }) to
                identityFor(message, owner, accounts, identities)
        }
        val outgoing = OutgoingMailStore(database)
        val draft = outgoing.create(account, seed)
        picked?.let { store.pick(draft.id, it) }
        if (mode ==
            ResponseMode.FORWARD
        ) {
            attachments?.let { forwardAttachments(it, outgoing, account, folder, uid, draft.id) }
        }
        return draft.id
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
    ): ResponseSeed {
        val legacy = accounts.first { it.id == account }.toLegacyAccount(accounts, identities)
        val subject = message.subject.orEmpty().replace(Regex("[\\r\\n]+"), " ")
        val quote = TextQuoteCreator(QuoteDateFormatter(UtGeneralSettingsManager()), UtQuoteResources)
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
        return ResponseSeed(
            to = addresses.to.joinToString(", ") { it.toEncodedString() },
            cc = addresses.cc.joinToString(", ") { it.toEncodedString() },
            subject = ResponseSubject.reply(subject),
            body = "\n\n" + quoted(QuoteStyle.PREFIX),
            inReplyTo = threading?.inReplyTo.orEmpty(),
            references = threading?.references.orEmpty(),
        )
    }
}
