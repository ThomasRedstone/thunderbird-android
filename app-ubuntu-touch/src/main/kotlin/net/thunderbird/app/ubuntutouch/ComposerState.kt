package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.text.input.TextFieldValue
import com.fsck.k9.message.QuotedTextMode
import net.thunderbird.app.ubuntutouch.ui.ComposeRequest
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.composer.ui.CcBccVisibility
import net.thunderbird.feature.mail.message.composer.ui.IdentityOption

internal enum class ComposeField(val label: String) {
    TO(
        "To",
    ),
    CC("Cc"),
    BCC("Bcc"),
    SUBJECT("Subject"),
    BODY("Message"),
}

internal data class ComposerState(
    val accounts: List<UtMailAccount>,
    val account: AccountId? = null,
    val items: List<OutgoingMail> = emptyList(),
    val selected: OutgoingMail? = null,
    val fields: Map<ComposeField, TextFieldValue> = emptyMap(),
    val dirty: Boolean = false,
    val busy: Boolean = false,
    val canCancel: Boolean = false,
    val cancelling: Boolean = false,
    val notice: String? = null,
    val confirmRetry: Boolean = false,
    val sentFolders: List<MailFolder> = emptyList(),
    val sentTarget: String? = null,
    val showSentSettings: Boolean = false,
    val attachments: List<OutgoingAttachment> = emptyList(),
    val identities: List<IdentityOption> = emptyList(),
    val identity: Int = 0,
    /** Thunderbird's "From" list: every identity of every account, so choosing one can move the draft. */
    val fromChoices: List<FromChoice> = emptyList(),
    /** The signature the chosen identity appends when the message is queued, shown below the body. */
    val signature: String? = null,
    val ccBcc: CcBccVisibility = CcBccVisibility(),
    val quoteMode: QuotedTextMode = QuotedTextMode.NONE,
    /**
     * The quote is the original's HTML, shown as text and sent as HTML. Thunderbird then offers "Edit quoted text",
     * which turns it into plain text the user can edit (QuotedMessagePresenter.onClickEditQuotedText).
     */
    val quoteHtml: Boolean = false,
    /** The draft was changed since it opened, so leaving it files it again in the Drafts folder. */
    val edited: Boolean = false,
    /** The composer is done (sent, discarded or left); the app returns to the message list. */
    val closed: Boolean = false,

    /** Thunderbird's "Read receipt" choice for this draft: sending adds `Disposition-Notification-To`. */
    val readReceipt: Boolean = false,
    /** Thunderbird's alreadyNotifiedUserOfEmptySubject: the next Queue with an empty subject goes through. */
    val emptySubjectNotified: Boolean = false,
) {
    override fun toString(): String = "ComposerState(redacted)"
}

/** One entry of the From drop-down: identity [index] of [account]. */
internal data class FromChoice(val account: AccountId, val index: Int, val option: IdentityOption)

internal sealed interface ComposerEvent {
    data class Account(val id: AccountId) : ComposerEvent

    /** Thunderbird's Write: a new message from [account], or from the default account when it is null or gone. */
    data class Write(val account: AccountId?) : ComposerEvent
    data class Resume(val request: ComposeRequest) : ComposerEvent
    data object New : ComposerEvent
    data class Open(val id: String) : ComposerEvent
    data class Change(val field: ComposeField, val value: TextFieldValue) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.Change(redacted)"
    }
    data class Keyboard(val field: ComposeField, val edit: MaliitTextEdit) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.Keyboard(redacted)"
    }
    data class SentFolder(val folder: String?) : ComposerEvent
    data object SentSettings : ComposerEvent

    /** A file handed over by Content Hub; the bytes are the user's and never printed. */
    class Attach(val name: String, val mimeType: String, val data: ByteArray) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.Attach(redacted)"
    }

    /** Several files from one Content Hub transfer. */
    data class AttachFiles(val files: List<ImportedFile>) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.AttachFiles(redacted)"
    }
    data class RemoveAttachment(val id: String) : ComposerEvent

    /** Files another app shared with us: a new draft is created with them attached. */
    data class Share(val files: List<ImportedFile>) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.Share(redacted)"
    }

    /** A `mailto:` link: a new draft with the link's fields; the user reviews it and taps Send. */
    data class Mailto(val seed: ResponseSeed) : ComposerEvent {
        override fun toString(): String = "ComposerEvent.Mailto(redacted)"
    }

    /** A send-failure notification: the account's Outbox. */
    data class ShowOutbox(val account: AccountId) : ComposerEvent
    data class Identity(val index: Int) : ComposerEvent

    /** A From choice of another account: the draft moves there, as in Thunderbird. */
    data class FromAccount(val account: AccountId, val index: Int) : ComposerEvent
    data object EditQuote : ComposerEvent
    data object Discard : ComposerEvent
    data object ExpandCcBcc : ComposerEvent
    data class QuotedText(val mode: QuotedTextMode) : ComposerEvent
    data class ReadReceipt(val requested: Boolean) : ComposerEvent
    data object Save : ComposerEvent
    data object Queue : ComposerEvent
    data object Send : ComposerEvent
    data object Retry : ComposerEvent
    data object ConfirmRetry : ComposerEvent
    data object CancelRetry : ComposerEvent
    data object Cancel : ComposerEvent
    data object Back : ComposerEvent
}
