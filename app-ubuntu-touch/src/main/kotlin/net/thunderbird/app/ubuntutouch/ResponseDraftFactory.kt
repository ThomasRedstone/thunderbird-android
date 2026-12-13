package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Message
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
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
internal class ResponseDraftFactory(private val database: MailDatabase) {
    fun create(account: AccountId, folder: String, uid: String, mode: ResponseMode): String {
        val accounts = AccountSettingsStorage(database).all()
        check(accounts.any { it.id == account }) { "Account absent" }
        val cached = PersistentBackendStorage(database, account.toString()).getFolder(folder)
        check(Flag.X_DOWNLOADED_FULL in cached.getMessageFlags(uid)) { "Download the complete message first" }
        val seed = cached.withCachedMessage(uid) { message ->
            val text = checkNotNull(plainTextBody(message)) { "A plain-text body is required" }
            seed(message, text, accounts, account, mode)
        }
        return OutgoingMailStore(
            database,
        ).create(account, MailSignatureStore(database).read(account).apply(seed, mode)).id
    }

    internal fun seed(
        message: Message,
        text: String,
        accounts: List<UtMailAccount>,
        account: AccountId,
        mode: ResponseMode,
    ): ResponseSeed {
        val legacy = accounts.first { it.id == account }.toLegacyAccount(accounts)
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
