package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.internet.MimeMessage
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.account.AccountId

/** What one send attempt of [FakeComposerOutbox] does. */
internal enum class SendOutcome { SENT, FAILED, UNCERTAIN }

/**
 * Thunderbird's Outbox as the composer sees it, held in memory: queueing builds the message the way the real
 * outbox does and removes the draft; a send attempt is decided by [decide]. The real engine is covered by
 * SharedSendPathTest, against a real SMTP and IMAP server.
 */
internal class FakeComposerOutbox(
    private val drafts: OutgoingMailStore,
    /** Runs inside each attempt before it is decided; blocks or throws to model a slow or cancelled send. */
    private val during: (MailOperation) -> Unit = {},
    private val decide: (attempt: Int) -> SendOutcome = { SendOutcome.SENT },
) : ComposerOutbox {
    private val entries = linkedMapOf<String, OutgoingMail>()
    private var next = 1

    /** Every message built when queueing, in order. */
    val built = mutableListOf<MimeMessage>()
    var queued = 0
        private set
    var attempts = 0
        private set
    var sent = 0
        private set

    override fun queue(account: UtMailAccount, draft: String, identity: Identity?): OutgoingMail {
        built += drafts.build(account, draft, identity)
        queued++
        val id = "outbox-${next++}"
        val entry = drafts.get(account.id, draft).copy(id = id, state = OutgoingState.QUEUED)
        entries[id] = entry
        drafts.handedOver(account.id, draft)
        return entry
    }

    /** Each draft whose Drafts-folder copy was dropped, as account to draft id, in order. */
    val discardedCopies = mutableListOf<Pair<AccountId, String>>()

    override fun discardDraftCopy(account: AccountId, draft: String) {
        discardedCopies += account to draft
    }

    override fun list(account: AccountId): List<OutgoingMail> = entries.values.toList()

    override fun find(account: AccountId, id: String): OutgoingMail? = entries[id]

    override fun owns(id: String) = id.startsWith("outbox-")

    override fun send(
        account: AccountId,
        id: String,
        operation: MailOperation,
        retry: Boolean,
        acknowledge: Boolean,
    ): String? {
        var entry = checkNotNull(entries[id])
        if (retry) {
            check(!entry.hasUncertainAttempt || acknowledge) { "Duplicate risk needs an explicit decision" }
            entry = entry.copy(state = OutgoingState.QUEUED).also { entries[id] = it }
        }
        if (entry.hasUncertainAttempt && !acknowledge) return "Not sent. The reason is shown with the message."
        attempts++
        val outcome = try {
            during(operation)
            decide(attempts)
        } catch (_: MailOperationCancelledException) {
            SendOutcome.FAILED
        }
        return when (outcome) {
            SendOutcome.SENT -> {
                entries.remove(id)
                sent++
                "Sent"
            }

            SendOutcome.FAILED -> {
                entries[id] = entry.copy(state = OutgoingState.FAILED, error = "Fixture failure")
                "Not sent. The reason is shown with the message."
            }

            SendOutcome.UNCERTAIN -> {
                entries[id] = entry.copy(state = OutgoingState.UNCERTAIN, hasUncertainAttempt = true)
                "Not sent. The reason is shown with the message."
            }
        }
    }
}
