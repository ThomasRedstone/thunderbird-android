package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.text.input.TextFieldValue
import net.thunderbird.app.ubuntutouch.ui.ComposeRequest
import net.thunderbird.feature.account.AccountId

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
    val sentCopy: SentCopy? = null,
    val confirmCopy: Boolean = false,
    val showSentSettings: Boolean = false,
    val attachments: List<OutgoingAttachment> = emptyList(),
) {
    override fun toString(): String = "ComposerState(redacted)"
}

internal sealed interface ComposerEvent {
    data class Account(val id: AccountId) : ComposerEvent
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
    data object FileSent : ComposerEvent
    data object ReviewCopy : ComposerEvent
    data object ConfirmCopy : ComposerEvent
    data object CancelCopy : ComposerEvent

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
    data object Save : ComposerEvent
    data object Queue : ComposerEvent
    data object Send : ComposerEvent
    data object Retry : ComposerEvent
    data object ConfirmRetry : ComposerEvent
    data object CancelRetry : ComposerEvent
    data object Cancel : ComposerEvent
    data object Back : ComposerEvent
}
