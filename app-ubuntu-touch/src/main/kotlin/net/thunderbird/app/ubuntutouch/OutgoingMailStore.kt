package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.K9MailLib
import com.fsck.k9.mail.internet.MessageIdGenerator
import com.fsck.k9.mail.internet.MimeMessage
import com.fsck.k9.mail.internet.MimeMessageHelper
import com.fsck.k9.mail.internet.MimeMultipart
import com.fsck.k9.mail.internet.TextBody
import com.fsck.k9.message.DraftIdentityHeader
import com.fsck.k9.message.DraftMessageFormat
import com.fsck.k9.message.IdentityHeaderWriter
import com.fsck.k9.message.QuotedTextMode
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Date
import java.util.UUID
import net.thunderbird.app.ubuntutouch.settings.UtAccountLegacySettings
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.composer.response.AttachmentParts
import net.thunderbird.feature.mail.message.composer.response.DraftAttachment
import net.thunderbird.feature.mail.message.composer.response.IdentitySignature
import net.thunderbird.feature.mail.message.composer.response.MessageAttachment
import net.thunderbird.feature.mail.message.composer.response.MessageHeaderBuilder
import net.thunderbird.feature.mail.message.composer.response.fromAddress
import net.thunderbird.feature.mail.message.composer.response.replyToAddresses
import net.thunderbird.feature.mail.message.composer.ui.splitQuotedText

internal enum class OutgoingState { DRAFT, QUEUED, SENDING, SENT, FAILED, UNCERTAIN }

internal data class OutgoingMail(
    val id: String,
    val recipients: String,
    val subject: String,
    val body: String,
    val messageId: String,
    val state: OutgoingState,
    val hasUncertainAttempt: Boolean = false,
    val cc: String = "",
    val bcc: String = "",
    val inReplyTo: String = "",
    val references: String = "",
    /** Why the last send attempt failed (shared-engine outbox only). */
    val error: String? = null,
) {
    override fun toString(): String = "OutgoingMail(id=$id, state=$state)"
}

/** A file attached to a draft. The name is the user's own, so it never reaches logs. */
internal data class OutgoingAttachment(val id: String, val name: String, val mimeType: String, val size: Long) {
    override fun toString(): String = "OutgoingAttachment(id=$id, size=$size)"
}

/** One application owner. All access is account-scoped and blocking; callers must use IO. */
@Suppress("TooManyFunctions", "MagicNumber") // SQL projections/state transitions form one persistence contract.
internal class OutgoingMailStore(
    private val database: MailDatabase,
    /** Thunderbird's privacy settings, read each time a message is built. */
    private val privacy: () -> UtPrivacySettings = { UtPrivacySettings() },
) {
    fun create(account: AccountId, seed: ResponseSeed = ResponseSeed()): OutgoingMail {
        validate(listOf(seed.to, seed.cc, seed.bcc, seed.subject, seed.inReplyTo, seed.references), seed.body)
        val id = UUID.randomUUID().toString()
        database.execute(
            """INSERT INTO outgoing(id,account,recipients,subject,body,message_id,state,cc,bcc,in_reply_to,thread_references)
                VALUES(?,?,?,?,?,?,'DRAFT',?,?,?,?)""",
            id, account.toString(), seed.to, seed.subject, seed.body, "<$id@mail.invalid>", seed.cc, seed.bcc,
            seed.inReplyTo, seed.references,
        )
        return get(account, id)
    }

    fun list(account: AccountId): List<OutgoingMail> = database.query(
        "SELECT id,recipients,subject,body,message_id,state,uncertain_attempt,cc,bcc,in_reply_to,thread_references " +
            "FROM outgoing " +
            "WHERE account=? ORDER BY rowid DESC",
        account.toString(),
    ) {
        OutgoingMail(
            getText(0),
            getText(1),
            getText(2),
            getText(3),
            getText(4),
            OutgoingState.valueOf(getText(5)),
            getLong(6) != 0L,
            getText(7),
            getText(8),
            getText(9),
            getText(10),
        )
    }

    fun get(account: AccountId, id: String): OutgoingMail = list(account).single { it.id == id }

    fun save(
        account: AccountId,
        id: String,
        recipients: String,
        subject: String,
        body: String,
        cc: String = "",
        bcc: String = "",
    ): OutgoingMail =
        database.transaction {
            check(get(account, id).state == OutgoingState.DRAFT) { "Only drafts can be edited" }
            val headers = listOf(recipients, cc, bcc, subject)
            validate(headers, body)
            database.execute(
                "UPDATE outgoing SET recipients=?,subject=?,body=?,cc=?,bcc=? WHERE account=? AND id=?",
                recipients,
                subject,
                body,
                cc,
                bcc,
                account.toString(),
                id,
            )
            get(account, id)
        }

    /**
     * Builds the message with Thunderbird's header builder (a real
     * Message-ID, Reply-To, threading headers) and returns it unsent for the engine's Outbox. The draft stays until
     * the caller has saved the result, then goes with [delete].
     */
    fun build(account: UtMailAccount, id: String, identity: Identity? = null): MimeMessage =
        compose(account, id, identity, forDrafts = false)

    /**
     * The same message as [build] for the Drafts folder: flagged as a draft, kept as typed (no signature added, and
     * recipients that do not parse yet are left out), and allowed to have no recipient.
     */
    fun buildDraft(account: UtMailAccount, id: String, identity: Identity? = null): MimeMessage =
        compose(account, id, identity, forDrafts = true)

    private fun compose(account: UtMailAccount, id: String, identity: Identity?, forDrafts: Boolean): MimeMessage {
        val draft = get(account.id, id)
        check(draft.state == OutgoingState.DRAFT)
        fun recipients(text: String) = if (forDrafts) {
            runCatching { parseRecipientField(text) }.getOrDefault(emptyList())
        } else {
            parseRecipientField(text)
        }
        val to = recipients(draft.recipients)
        val cc = recipients(draft.cc)
        val bcc = recipients(draft.bcc)
        require(forDrafts || to.isNotEmpty() || cc.isNotEmpty() || bcc.isNotEmpty()) {
            "At least one recipient is required"
        }
        val extras = draftExtras.get(id)
        val files = attachmentData(account.id, id)
        // Thunderbird sends the quoted original only while it is shown (QuotedMessagePresenter.includeQuotedText):
        // a removed quote stays in the draft, so it can be brought back, but is left out of the message.
        val quoteRemoved = !forDrafts && extras?.quotedTextMode == QuotedTextMode.HIDE
        val body = if (quoteRemoved) withoutQuote(draft.body) else draft.body
        val html = if (quoteRemoved) null else htmlPart(account.id, id, body, identity, forDrafts, extras)
        val sentBody = if (forDrafts) body else signedText(account.id, body, identity, extras)
        val message = MimeMessage()
        MessageHeaderBuilder(MessageIdGenerator.getInstance()).apply {
            sentDate = Date()
            val hidden = privacy()
            hideTimeZone = hidden.hideTimeZone
            userAgent = USER_AGENT.takeUnless { hidden.hideUserAgent }
            from = identity?.fromAddress() ?: Address(account.address)
            this.to = to.toTypedArray().takeIf { it.isNotEmpty() }
            this.cc = cc.toTypedArray().takeIf { it.isNotEmpty() }
            this.bcc = bcc.toTypedArray().takeIf { it.isNotEmpty() }
            subject = draft.subject
            requestReadReceipt = draftExtras.readReceipt(id)
            replyTo = identity?.replyToAddresses()?.takeIf { it.isNotEmpty() }
            inReplyTo = draft.inReplyTo.takeIf { it.isNotEmpty() }
            references = draft.references.takeIf { it.isNotEmpty() }
        }.build(message)
        message.setHeader("MIME-Version", "1.0")
        if (forDrafts) {
            message.setFlag(net.thunderbird.core.common.mail.Flag.DRAFT, true)
            // Thunderbird's MessageBuilder adds this to drafts so the identity comes back when the draft is reopened.
            identity?.let {
                val header = draftHeader(account, draft.body.length, it, extras, html != null)
                message.addHeader(K9MailLib.IDENTITY_HEADER, IdentityHeaderWriter.build(header))
            }
        }
        setContent(message, sentBody, html, files)
        return message
    }

    /** The text as sent: with the identity's signature (or the one the draft held) added, when there is an identity. */
    private fun signedText(account: AccountId, body: String, identity: Identity?, extras: DraftExtras?): String =
        identity?.let { signed(account, body, it.withDraftSignature(extras)) } ?: body

    /** The message body: text alone, text with its HTML alternative, or either with the attachments. */
    private fun setContent(message: MimeMessage, text: String, html: String?, files: List<AttachmentData>) {
        if (html != null) {
            MimeMessageHelper.setBody(message, AttachmentParts.withHtml(TextBody(text), TextBody(html), files))
        } else if (files.isEmpty()) {
            message.setHeader("Content-Type", "text/plain; charset=utf-8")
            message.body = TextBody(text)
            message.setEncoding("quoted-printable")
        } else {
            MimeMessageHelper.setBody(message, multipartWith(text, files))
        }
    }

    private fun draftHeader(
        account: UtMailAccount,
        bodyLength: Int,
        identity: Identity,
        extras: DraftExtras?,
        hasHtml: Boolean,
    ) = DraftIdentityHeader(
        bodyLength = bodyLength,
        name = identity.name.orEmpty(),
        email = identity.email.orEmpty(),
        quotedTextMode = extras?.quotedTextMode ?: QuotedTextMode.SHOW,
        quoteStyle = extras?.quoteStyle ?: accountQuoteStyle(account),
        messageFormat = if (hasHtml) DraftMessageFormat.HTML else DraftMessageFormat.TEXT,
        signature = extras?.signature,
        signatureIsHtml = extras?.signatureIsHtml ?: false,
    )

    private fun accountQuoteStyle(account: UtMailAccount): QuoteStyle =
        placement.apply(account.toLegacyAccount(listOf(account))).quoteStyle

    /**
     * The HTML part to send: a reopened draft's own, else the quoted HTML of an HTML original with the user's text
     * inserted, as Thunderbird builds it. Null for anything else, which is sent as plain text.
     */
    private fun htmlPart(
        account: AccountId,
        id: String,
        body: String,
        identity: Identity?,
        forDrafts: Boolean,
        extras: DraftExtras?,
    ): String? {
        val quoted = draftExtras.quotedHtml(id)
        val signature = identity?.withDraftSignature(extras)?.takeUnless { forDrafts }
            ?.let { IdentitySignature.block(it) }?.takeUnless { body.contains(it) }
        return extras?.htmlFor(body)
            ?: quoted?.build(body, signature, placement.signatureBeforeQuote(account), sending = !forDrafts)
    }

    /** A signature the draft was saved with replaces the identity's, as Thunderbird's composer keeps it. */
    private fun Identity.withDraftSignature(extras: DraftExtras?): Identity = extras?.signature?.let {
        copy(signature = it, signatureUse = true, signatureIsHtml = extras.signatureIsHtml)
    } ?: this

    /** The body with the identity's signature placed as Thunderbird's `TextBodyBuilder` places it. */
    private fun signed(account: AccountId, body: String, identity: Identity): String {
        val quote = if (placement.signatureBeforeQuote(account)) {
            splitQuotedText(body, UtQuoteResources.messageHeaderSeparator())
        } else {
            null
        }
        return if (quote == null || quote.reply.length == body.length) {
            IdentitySignature.appendTo(body, identity)
        } else {
            IdentitySignature.insertBeforeQuote(body, identity, quote.reply.length)
        }
    }

    private fun withoutQuote(body: String): String =
        splitQuotedText(body, UtQuoteResources.messageHeaderSeparator())?.reply?.trimEnd() ?: body

    private val draftExtras by lazy { OutgoingDraftExtras(database) }

    /** Whether the draft shows or has removed its quoted original; null for a draft that never said. */
    fun quotedTextMode(id: String): QuotedTextMode? = draftExtras.get(id)?.quotedTextMode

    /** Whether the draft's quote is sent as the original's HTML (a reply or forward of an HTML message). */
    fun hasHtmlQuote(id: String): Boolean = draftExtras.quotedHtml(id) != null || draftExtras.get(id)?.html != null

    /**
     * Thunderbird's forcePlainText after "Edit quoted text": the HTML quote is dropped, so the message goes as the
     * plain text the user edits.
     */
    fun editQuoteAsText(id: String) = database.transaction {
        draftExtras.dropQuotedHtml(id)
        draftExtras.get(id)?.let { draftExtras.put(id, it.copy(html = null, textAtOpen = null)) }
    }

    /** Stores the quoted-text mode with the draft, so sending, the Drafts copy and a reopen all follow it. */
    fun setQuotedTextMode(id: String, mode: QuotedTextMode) = database.transaction {
        draftExtras.put(id, (draftExtras.get(id) ?: DraftExtras()).copy(quotedTextMode = mode))
    }

    /** Whether the draft asks the recipients for a read receipt when it is sent. */
    fun readReceipt(id: String): Boolean = draftExtras.readReceipt(id)

    fun setReadReceipt(id: String, requested: Boolean) = draftExtras.setReadReceipt(id, requested)

    private val placement by lazy { UtAccountLegacySettings(database, UtAccountSyncSettings(database)) }

    /** A row of the old outbox the shared engine's Outbox has yet to take over. */
    class HandOver(val id: String, val state: OutgoingState, val hasUncertainAttempt: Boolean, val mime: ByteArray) {
        val risky get() = hasUncertainAttempt || state == OutgoingState.UNCERTAIN || state == OutgoingState.SENDING
    }

    /** Queued, failed, uncertain and interrupted rows with their frozen MIME. Drafts and sent rows stay here. */
    fun handOverCandidates(account: AccountId): List<HandOver> = database.query(
        "SELECT id,state,uncertain_attempt,mime FROM outgoing WHERE account=? AND mime IS NOT NULL " +
            "AND state IN ('QUEUED','FAILED','UNCERTAIN','SENDING') ORDER BY rowid",
        account.toString(),
    ) { HandOver(getText(0), OutgoingState.valueOf(getText(1)), getLong(2) != 0L, getBlob(3)) }

    /** Removes a row the engine's Outbox has taken over, whatever its state was. */
    fun handedOver(account: AccountId, id: String) = database.transaction {
        database.execute("DELETE FROM outgoing_attachments WHERE outgoing=?", id)
        database.execute("DELETE FROM outgoing WHERE account=? AND id=?", account.toString(), id)
    }

    /**
     * Moves a draft to another account, as choosing another account's identity in Thunderbird's "From" does. Its
     * attachments and extras are keyed by the draft, so they move with it.
     */
    fun moveDraft(from: AccountId, id: String, to: AccountId): OutgoingMail = database.transaction {
        check(get(from, id).state == OutgoingState.DRAFT) { "Only drafts can move" }
        database.execute("UPDATE outgoing SET account=? WHERE account=? AND id=?", to.toString(), from.toString(), id)
        get(to, id)
    }

    fun delete(account: AccountId, id: String) = database.transaction {
        check(get(account, id).state != OutgoingState.SENDING)
        database.execute("DELETE FROM outgoing_attachments WHERE outgoing=?", id)
        database.execute("DELETE FROM outgoing WHERE account=? AND id=?", account.toString(), id)
    }

    /** Adds one file to a draft. The bytes stay in the draft until queueing freezes them into the MIME. */
    fun attach(account: AccountId, id: String, name: String, mimeType: String, data: ByteArray): OutgoingAttachment =
        database.transaction {
            require(data.isNotEmpty()) { "The file is empty" }
            insertAttachment(account, id, name, mimeType, data)
        }

    private fun insertAttachment(
        account: AccountId,
        id: String,
        name: String,
        mimeType: String,
        data: ByteArray,
    ): OutgoingAttachment {
        check(get(account, id).state == OutgoingState.DRAFT) { "Only drafts can be edited" }
        val existing = attachments(account, id)
        require(existing.size < MAX_ATTACHMENTS) { "Too many attachments" }
        require(existing.sumOf { it.size } + data.size <= MAX_ATTACHMENT_BYTES) { "Attachments are too large" }
        val attachment = OutgoingAttachment(
            UUID.randomUUID().toString(),
            cleanFileName(name),
            cleanMimeType(mimeType),
            data.size.toLong(),
        )
        database.execute(
            "INSERT INTO outgoing_attachments(id,outgoing,position,name,mime_type,size,data) VALUES(?,?,?,?,?,?,?)",
            attachment.id,
            id,
            existing.size,
            attachment.name,
            attachment.mimeType,
            attachment.size,
            data,
        )
        return attachment
    }

    /**
     * Puts a file of a reopened draft back, byte for byte. Unlike [attach] an empty file is kept, since a draft that
     * had one must send it again; the count and size limits still hold, and fail the reopen rather than drop the file.
     */
    fun restoreAttachment(account: AccountId, id: String, file: DraftAttachment): OutgoingAttachment =
        database.transaction {
            val attachment = insertAttachment(account, id, file.name, file.mimeType, file.bytes)
            file.contentId?.takeIf { file.inline }?.let { draftExtras.markInline(attachment.id, it) }
            attachment
        }

    fun attachments(account: AccountId, id: String): List<OutgoingAttachment> {
        get(account, id)
        return database.query(
            "SELECT id,name,mime_type,size FROM outgoing_attachments WHERE outgoing=? ORDER BY position,rowid",
            id,
        ) { OutgoingAttachment(getText(0), getText(1), getText(2), getLong(3)) }
    }

    fun removeAttachment(account: AccountId, id: String, attachmentId: String) = database.transaction {
        check(get(account, id).state == OutgoingState.DRAFT) { "Only drafts can be edited" }
        database.execute("DELETE FROM outgoing_attachments WHERE outgoing=? AND id=?", id, attachmentId)
    }

    private class AttachmentData(
        val attachment: OutgoingAttachment,
        val bytes: ByteArray,
        override val contentId: String? = null,
    ) : MessageAttachment {
        override val inline: Boolean get() = contentId != null
        override val name: String get() = attachment.name
        override val mimeType: String get() = attachment.mimeType
        override val size: Long get() = attachment.size
        override fun openStream(): InputStream = ByteArrayInputStream(bytes)
    }

    private fun attachmentData(account: AccountId, id: String): List<AttachmentData> =
        draftExtras.inline(id).let { inline ->
            attachments(account, id).map { attachment ->
                AttachmentData(
                    attachment,
                    database.query(
                        "SELECT data FROM outgoing_attachments WHERE outgoing=? AND id=?",
                        id,
                        attachment.id,
                    ) {
                        getBlob(0)
                    }.single(),
                    inline[attachment.id],
                )
            }
        }

    /** Thunderbird's recipe (multipart/mixed, text first, base64 attachment parts) from the shared builder. */
    private fun multipartWith(text: String, files: List<AttachmentData>): MimeMultipart =
        AttachmentParts.mixed(TextBody(text), files)

    private fun cleanFileName(name: String): String {
        val last = name.substringAfterLast('/').substringAfterLast('\\')
        val clean = last.filter { it >= ' ' && it != '\u007f' }.trim().take(MAX_NAME_LENGTH)
        return clean.ifEmpty { "attachment" }
    }

    private fun cleanMimeType(mimeType: String): String {
        val lower = mimeType.lowercase()
        return if (MIME_TYPE.matches(lower)) lower else "application/octet-stream"
    }

    private fun validate(headers: List<String>, body: String) {
        require(headers.all { it.length <= MAX_HEADER_LENGTH })
        require(body.length <= MAX_BODY_LENGTH)
        require(headers.all { header -> header.none { it in "\r\n" } }) { "Invalid header input" }
    }

    internal companion object {
        /** The User-Agent header added to sent mail unless the privacy setting hides it. */
        const val USER_AGENT = "Thunderbird for Ubuntu Touch"

        const val MAX_HEADER_LENGTH = 8192
        const val MAX_BODY_LENGTH = 2 * 1024 * 1024
        const val MAX_ATTACHMENTS = 20

        /** Total size of one draft's attachments; the composer warns as it nears this. */
        const val MAX_ATTACHMENT_BYTES = 25L * 1024 * 1024
        const val MAX_NAME_LENGTH = 200
        val MIME_TYPE = Regex("[a-z0-9][a-z0-9!#$&^_.+-]{0,126}/[a-z0-9][a-z0-9!#$&^_.+-]{0,126}")
    }
}
