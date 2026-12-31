package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.account.AccountId

/** What the composer needs of the shared engine's Outbox, so a screen can run without an engine in tests. */
internal interface ComposerOutbox {
    /** Builds the draft with Thunderbird's message builder, saves it in the Outbox and removes the draft. */
    fun queue(account: UtMailAccount, draft: String, identity: Identity?): OutgoingMail

    /**
     * Copies the draft into the account's Drafts folder so other clients see it. Returns false when the account has
     * no Drafts folder or the copy could not be stored; the draft is kept either way.
     */
    fun saveDraftCopy(account: UtMailAccount, draft: String, identity: Identity?): Boolean = false

    /** Removes the copy [saveDraftCopy] filed in the account's Drafts folder, if there is one. */
    fun discardDraftCopy(account: AccountId, draft: String) = Unit

    fun list(account: AccountId): List<OutgoingMail>

    fun find(account: AccountId, id: String): OutgoingMail?

    fun owns(id: String): Boolean

    /** Sends the Outbox (after [release]ing [id] first when retrying). Returns a notice for the user. */
    fun send(account: AccountId, id: String, operation: MailOperation, retry: Boolean, acknowledge: Boolean): String?
}

/** [ComposerOutbox] over Thunderbird's controller: the one send path when the shared engine is on. */
internal class SharedComposerOutbox(
    private val shared: UtSharedSync,
    private val drafts: OutgoingMailStore,
    private val accounts: UtAccountManager,
    private val mirror: ComposerDraftMirror,
) : ComposerOutbox {
    private val outbox get() = shared.outbox

    override fun queue(account: UtMailAccount, draft: String, identity: Identity?): OutgoingMail {
        val message = drafts.build(account, draft, identity)
        // Saved first: a crash before the draft goes leaves a draft nobody sends, never a lost message.
        val id = outbox.enqueue(account.id, message)
        drafts.handedOver(account.id, draft)
        // The Outbox now holds the message, so the copy in Drafts goes.
        mirror.discard(account.id, draft)
        return checkNotNull(outbox.find(account.id, id))
    }

    override fun saveDraftCopy(account: UtMailAccount, draft: String, identity: Identity?): Boolean {
        if (!shared.hasDraftsFolder(account.id)) return false
        return mirror.save(account.id, draft) { drafts.buildDraft(account, draft, identity) }
    }

    override fun discardDraftCopy(account: AccountId, draft: String) = mirror.discard(account, draft)

    override fun list(account: AccountId) = outbox.list(account)

    override fun find(account: AccountId, id: String) = outbox.find(account, id)

    override fun owns(id: String) = outbox.isOutboxId(id)

    override fun send(
        account: AccountId,
        id: String,
        operation: MailOperation,
        retry: Boolean,
        acknowledge: Boolean,
    ): String? {
        checkNotNull(accounts.findById(account)) { "Account not found" }
        shared.begin(account, operation).use { run ->
            if (retry) outbox.release(account, id, acknowledge)
            val result = run.sendOutbox()
            return when {
                outbox.find(account, id) != null -> "Not sent. The reason is shown with the message."
                result.copyPending -> "Sent. The Sent copy uploads with the next sync."
                else -> "Sent"
            }
        }
    }
}
