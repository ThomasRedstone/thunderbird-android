package net.thunderbird.app.ubuntutouch

import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.CancellationException
import net.thunderbird.feature.account.AccountId

internal enum class ExportBrokerState { CREATED, INITIATED, IN_PROGRESS, CHARGED, COLLECTED, ABORTED, FINALIZED }

internal data class ExportDestination(val id: String, val name: String) {
    override fun toString(): String = "ExportDestination(redacted)"
}

/** The adapter must pin the unique service owner, validate paths and authenticate signal senders. IO callers only. */
internal interface ContentExportBroker {
    fun destinations(): List<ExportDestination>

    /** Peers that accept [type] (a Content Hub type id such as "pictures"); brokers without typing list all peers. */
    fun destinations(type: String): List<ExportDestination> = destinations()
    fun create(destination: ExportDestination): ExportTransferReference
    fun create(destination: ExportDestination, type: String): ExportTransferReference = create(destination)
    fun start(reference: ExportTransferReference)
    fun charge(reference: ExportTransferReference, file: Path)
    fun state(reference: ExportTransferReference): ExportBrokerState
    fun abort(reference: ExportTransferReference)
    fun forget(reference: ExportTransferReference) = Unit
}

internal data class ExportReconcileResult(val record: ExportLeaseRecord?, val state: ExportBrokerState? = null)

/** One owner serializes prepare/send/recovery. Closing the window must not discard attached or uncertain files. */
internal class ContentExportController(
    private val exporter: CachedMessageExport,
    private val journal: ContentExportJournal,
    private val broker: ContentExportBroker,
    private val accountExists: (AccountId) -> Boolean,
    private val attachments: CachedAttachmentStore? = null,
) {
    private val active = mutableMapOf<UUID, ExportAuthorization>()

    @Synchronized
    @Suppress("TooGenericExceptionCaught") // Keep durable cleanup metadata on preparation failure.
    fun prepare(
        account: AccountId,
        folder: String,
        uid: String,
        authorized: () -> Boolean,
        checkActive: () -> Unit = {},
        handoff: (() -> Unit) -> Unit = { it() },
        attachment: AttachmentReference? = null,
    ): ExportLeaseRecord {
        check(accountExists(account) && authorized())
        check(journal.records().isEmpty()) { "Review pending exports before starting another" }
        var record: ExportLeaseRecord? = null
        var lease: PreparedAttachment? = null
        try {
            val reserve: (Path) -> Unit = { file ->
                record = journal.reserve(file, account)
                active[checkNotNull(record).id] = ExportAuthorization(authorized, handoff)
            }
            lease = if (attachment == null) {
                exporter.prepare(account, folder, uid, reserved = reserve, checkActive = checkActive)
            } else {
                checkNotNull(attachments).prepare(
                    account,
                    folder,
                    uid,
                    attachment,
                    reserved = reserve,
                    checkActive = checkActive,
                )
            }
            check(accountExists(account) && authorized())
            return journal.ready(checkNotNull(record))
        } catch (failure: Throwable) {
            try {
                lease?.close()
                record?.let { journal.currentRecord(it.id)?.let(::release) }
            } catch (cleanup: Throwable) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }

    @Synchronized
    fun attachments(key: MailMessageKey): List<CachedAttachment> {
        check(accountExists(key.account))
        return checkNotNull(attachments).list(key.account, key.folder, key.uid)
    }

    @Synchronized
    fun destinations(type: String = CONTENT_TYPE_ALL): List<ExportDestination> = broker.destinations(type)

    @Synchronized
    fun send(
        record: ExportLeaseRecord,
        destination: ExportDestination,
        type: String = CONTENT_TYPE_ALL,
    ): ExportReconcileResult {
        check(
            record.id in active && journal.currentRecord(record.id) == record && record.phase == ExportLeasePhase.READY,
        )
        if (!allowed(record)) return cancel(record.id)
        return preservingUncertainty(journal, record.id) {
            require(destination in broker.destinations(type))
            val reference = broker.create(destination, type)
            val attached = journal.attach(record, reference)
            broker.start(reference)
            val state = broker.state(reference)
            if (!allowed(record)) {
                cancel(record.id)
            } else if (journal.currentRecord(record.id) == attached && state == ExportBrokerState.IN_PROGRESS) {
                // Persist before sending. No recovery path retries an ambiguous Charge.
                journal.charging(attached)
                if (allowed(record)) {
                    checkNotNull(active[record.id]).handoff {
                        check(allowed(record))
                        broker.charge(reference, journal.file(attached))
                    }
                    poll(record.id)
                } else {
                    cancel(record.id)
                }
            } else {
                observed(record.id, reference, state)
            }
        }
    }

    @Synchronized
    fun poll(id: UUID): ExportReconcileResult {
        val record = journal.currentRecord(id)
        val reference = record?.transfer
        return if (reference == null) {
            ExportReconcileResult(record)
        } else {
            preservingUncertainty(journal, id) { observed(id, reference, broker.state(reference)) }
        }
    }

    @Synchronized
    fun cancel(id: UUID): ExportReconcileResult {
        val record = journal.currentRecord(id)
        val reference = record?.transfer
        return when {
            record == null -> ExportReconcileResult(null)

            reference == null -> {
                release(record)
                ExportReconcileResult(null)
            }

            else -> preservingUncertainty(journal, id) {
                broker.abort(reference)
                poll(id)
            }
        }
    }

    /** Explicit user review only. Removing this private copy does not recall any destination copy. */
    @Synchronized
    fun discardLocalCopy(expected: ExportLeaseRecord): ExportReconcileResult {
        require(expected.phase.hasTransfer)
        check(journal.currentRecord(expected.id) == expected) { "Export changed; review again" }
        release(expected)
        return ExportReconcileResult(null)
    }

    @Synchronized
    fun recover(): List<ExportReconcileResult> = journal.records().map { record ->
        if (!accountExists(record.account) || (record.id in active && !allowed(record))) {
            cancel(record.id)
        } else if (!record.phase.hasTransfer && record.id !in active) {
            release(record)
            ExportReconcileResult(null)
        } else {
            poll(record.id)
        }
    }

    /** Duplicate/late notifications cannot target a different owner/path or resurrect an already released export. */
    @Synchronized
    fun observed(id: UUID, reference: ExportTransferReference, state: ExportBrokerState): ExportReconcileResult {
        val record = journal.currentRecord(id)
        return when {
            record == null -> ExportReconcileResult(null)

            record.transfer != reference -> ExportReconcileResult(record)

            state == ExportBrokerState.ABORTED || state == ExportBrokerState.FINALIZED -> {
                release(record)
                ExportReconcileResult(null, state)
            }

            else -> ExportReconcileResult(record, state)
        }
    }

    private fun allowed(record: ExportLeaseRecord): Boolean =
        accountExists(record.account) && active[record.id]?.allowed?.invoke() == true

    private fun release(record: ExportLeaseRecord) {
        journal.release(record)
        active -= record.id
        record.transfer?.let { runCatching { broker.forget(it) } }
    }
}

private fun ContentExportJournal.currentRecord(id: UUID): ExportLeaseRecord? = records().singleOrNull { it.id == id }

private class ExportAuthorization(val allowed: () -> Boolean, val handoff: (() -> Unit) -> Unit)

private fun preservingUncertainty(
    journal: ContentExportJournal,
    id: UUID,
    work: () -> ExportReconcileResult,
): ExportReconcileResult = try {
    work()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    ExportReconcileResult(journal.currentRecord(id))
}
