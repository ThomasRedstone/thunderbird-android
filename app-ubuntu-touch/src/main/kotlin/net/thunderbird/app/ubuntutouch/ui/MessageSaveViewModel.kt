package net.thunderbird.app.ubuntutouch.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.AttachmentReference
import net.thunderbird.app.ubuntutouch.CONTENT_TYPE_ALL
import net.thunderbird.app.ubuntutouch.CachedAttachment
import net.thunderbird.app.ubuntutouch.ContentExportController
import net.thunderbird.app.ubuntutouch.ContentHubChange
import net.thunderbird.app.ubuntutouch.ExportDestination
import net.thunderbird.app.ubuntutouch.ExportLeasePhase
import net.thunderbird.app.ubuntutouch.ExportLeaseRecord
import net.thunderbird.app.ubuntutouch.ExportReconcileResult
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.contentHubTypeFor
import net.thunderbird.core.ui.contract.mvi.BaseViewModel
import net.thunderbird.feature.account.AccountId

internal data class MessageSaveState(
    val busy: Boolean = false,
    val pending: ExportReconcileResult? = null,
    val destinations: List<ExportDestination> = emptyList(),
    val notice: String? = null,
    val confirmDiscard: Boolean = false,
    val attachments: List<CachedAttachment> = emptyList(),
    /** Attachment picker is for handing a file to another app (Open) rather than for saving it. */
    val opening: Boolean = false,
    /** Content Hub type used to list and create transfers for the prepared file. */
    val contentType: String = CONTENT_TYPE_ALL,
) {
    override fun toString(): String = "MessageSaveState(redacted)"
}

internal sealed interface MessageSaveEvent {
    data class Prepare(
        val account: AccountId,
        val folder: String,
        val uid: String,
        val attachment: AttachmentReference? = null,
        val open: Boolean = false,
    ) : MessageSaveEvent {
        override fun toString(): String = "Prepare(redacted)"
    }
    data class Attachments(val key: MailMessageKey, val open: Boolean = false) : MessageSaveEvent {
        override fun toString(): String = "Attachments(redacted)"
    }
    data class PrepareAttachment(
        val key: MailMessageKey,
        val ordinal: Int,
        val expectedName: String,
        val expectedMimeType: String,
        val open: Boolean = false,
    ) : MessageSaveEvent {
        override fun toString(): String = "PrepareAttachment(redacted)"
    }
    data class Select(val destination: ExportDestination) : MessageSaveEvent
    data object Refresh : MessageSaveEvent
    data object Cancel : MessageSaveEvent
    data object ReviewDiscard : MessageSaveEvent
    data object ConfirmDiscard : MessageSaveEvent
    data object Keep : MessageSaveEvent
}

/** Foreground owner. Restart recovery never repeats Charge; leaving this model retains durable transfer records. */
internal class MessageSaveViewModel(
    private val controller: ContentExportController,
    private val accounts: UtAccountManager,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    changes: Flow<ContentHubChange> = emptyFlow(),
) : BaseViewModel<MessageSaveState, MessageSaveEvent, Nothing>(initialState = MessageSaveState(busy = true)),
    AutoCloseable {
    private var uiState: MessageSaveState
        get() = state.value
        set(value) = updateState { value }

    init {
        scope.launch { perform { recover() } }
        scope.launch {
            changes.collect { change ->
                state.first { !it.busy }
                if (state.value.pending?.record?.transfer == change.reference) event(MessageSaveEvent.Refresh)
            }
        }
    }

    override fun event(event: MessageSaveEvent) {
        if (state.value.busy) return
        when (event) {
            MessageSaveEvent.ReviewDiscard -> uiState = state.value.copy(confirmDiscard = true)

            MessageSaveEvent.Keep -> uiState = state.value.copy(confirmDiscard = false)

            else -> {
                val initial = state.value
                uiState = initial.copy(busy = true)
                scope.launch { perform { act(event, initial) } }
            }
        }
    }

    private fun act(event: MessageSaveEvent, initial: MessageSaveState): MessageSaveState {
        val record = initial.pending?.record
        return when (event) {
            is MessageSaveEvent.Attachments -> {
                check(record == null)
                MessageSaveState(attachments = controller.attachments(event.key), opening = event.open)
            }

            is MessageSaveEvent.PrepareAttachment -> {
                check(record == null)
                val attachment = controller.attachments(event.key).getOrNull(event.ordinal)
                    ?: error("Attachment absent")
                check(attachment.displayName == event.expectedName && attachment.mimeType == event.expectedMimeType) {
                    "Cached attachment changed; reopen the message"
                }
                prepare(
                    attachment.reference.account,
                    attachment.reference.folder,
                    attachment.reference.uid,
                    attachment.reference,
                    contentTypeFor(event.open, attachment.mimeType),
                )
            }

            is MessageSaveEvent.Prepare -> {
                check(record == null)
                prepare(
                    event.account,
                    event.folder,
                    event.uid,
                    event.attachment,
                    contentTypeFor(
                        event.open,
                        initial.attachments.firstOrNull { it.reference == event.attachment }?.mimeType.also {
                            check(!event.open || it != null) { "Attachment absent" }
                        },
                    ),
                )
            }

            is MessageSaveEvent.Select -> {
                check(event.destination in initial.destinations)
                MessageSaveState(
                    pending = controller.send(checkNotNull(record), event.destination, initial.contentType),
                )
            }

            MessageSaveEvent.Cancel -> MessageSaveState(pending = record?.let { controller.cancel(it.id) })

            MessageSaveEvent.ConfirmDiscard -> {
                check(initial.confirmDiscard)
                MessageSaveState(pending = record?.let { controller.discardLocalCopy(it) })
            }

            else -> refresh(record, initial.contentType)
        }
    }

    private fun prepare(
        accountId: AccountId,
        folder: String,
        uid: String,
        attachment: AttachmentReference?,
        contentType: String = CONTENT_TYPE_ALL,
    ): MessageSaveState {
        val account = checkNotNull(accounts.findById(accountId))
        val ready = controller.prepare(
            account.id,
            folder,
            uid,
            authorized = { accounts.findById(account.id) === account },
            handoff = { send -> accounts.withCurrentAccount(account, send) },
            attachment = attachment,
        )
        return MessageSaveState(
            pending = ExportReconcileResult(ready),
            destinations = controller.destinations(contentType),
            contentType = contentType,
        )
    }

    private fun refresh(record: ExportLeaseRecord?, contentType: String): MessageSaveState {
        if (record == null) return recover()
        val current = controller.poll(record.id)
        val destinations = if (current.record?.phase ==
            ExportLeasePhase.READY
        ) {
            controller.destinations(contentType)
        } else {
            emptyList()
        }
        return MessageSaveState(pending = current, destinations = destinations, contentType = contentType)
    }

    private fun recover(): MessageSaveState {
        val recovered = controller.recover()
        check(recovered.size <= 1) { "Multiple pending exports require review" }
        return MessageSaveState(pending = recovered.singleOrNull())
    }

    private suspend fun perform(action: () -> MessageSaveState) {
        try {
            uiState = withContext(Dispatchers.IO) { action() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val recovered = withContext(Dispatchers.IO) { runCatching { recover() }.getOrNull() }
            uiState = (recovered ?: state.value).copy(
                busy = false,
                destinations = emptyList(),
                confirmDiscard = false,
                notice = "Unable to save. Cached mail and pending transfers are retained.",
            )
        }
    }

    suspend fun flushForClose(): Boolean {
        state.first { !it.busy }
        return true
    }

    override fun close() {
        scope.cancel()
    }
}

/** Saving lists every receiver; opening narrows the picker to apps Content Hub says can take this type. */
private fun contentTypeFor(open: Boolean, mimeType: String?): String =
    if (open) contentHubTypeFor(checkNotNull(mimeType)) else CONTENT_TYPE_ALL
