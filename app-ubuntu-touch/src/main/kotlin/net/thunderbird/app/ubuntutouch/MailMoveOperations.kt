package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.CancellationException

internal data class MoveDestination(val folder: MailFolder, val ready: Boolean, val generation: Long? = null) {
    override fun toString(): String = "MoveDestination(redacted)"
}
internal data class MoveView(
    val move: MailMove,
    val retained: MailMovePayloadInfo?,
    val sameConnection: Boolean,
    val accountName: String = "",
) {
    override fun toString(): String = "MoveView(redacted)"
}
internal data class MoveSource(
    val key: MailMessageKey,
    val subject: String,
    val verified: Boolean,
    val generation: Long? = null,
) {
    override fun toString(): String = "MoveSource(redacted)"
}
internal data class MoveOverview(
    val source: MoveSource? = null,
    val destinations: List<MoveDestination> = emptyList(),
    val history: List<MoveView> = emptyList(),
    val roles: Map<MailFolderRole, String> = emptyMap(),
) {
    override fun toString(): String = "MoveOverview(redacted)"
}

internal interface MailMoveOperations {
    fun overview(source: MailMessageKey?): MoveOverview
    fun verify(source: MailMessageKey, operation: MailOperation)
    fun syncDestination(source: MailMessageKey, target: String, operation: MailOperation)
    fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?)
    fun enqueue(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole? = null,
        kind: MailMoveKind = MailMoveKind.MOVE,
        acknowledgeDuplicateRisk: Boolean = false,
    ): MailMove
    fun submit(move: MailMove, operation: MailOperation, acknowledgeDuplicateRisk: Boolean): MailMove
    fun reconcile(move: MailMove, operation: MailOperation): Boolean
    fun cancelQueued(move: MailMove)
    fun retained(move: MailMove, offset: Long): MailSourcePage
}

/** Blocking foreground operations. Merely opening history or selecting a destination never contacts a server. */
internal class PersistentMailMoveOperations(
    private val database: MailDatabase,
    private val accounts: UtAccountManager,
    private val sessions: ForegroundMailSessionFactory,
    private val stores: UtMessageStoreProvider,
) : MailMoveOperations {
    private val moves = MailMoveStore(database, stores)
    private val payloads = MailMovePayloadStore(database, stores)
    private val reads = StoreMailReads(stores)
    private val origins = MessageOriginStore(database)
    private val roles = MailFolderRoleStore(database, stores)
    private val runner = MailMoveRunner(moves, SessionMailMoveTransport(sessions))

    override fun overview(source: MailMessageKey?): MoveOverview {
        val all = accounts.findAll()
        val history = all.flatMap { account ->
            moves.list(account.id).map {
                MoveView(
                    it,
                    payloads.info(account.id, it.id),
                    it.binding == mailCacheBinding(account),
                    account.displayName,
                )
            }
        }
        val owner = source?.let { accounts.findById(it.account) }
        if (source == null || owner == null) return MoveOverview(history = history)
        val folders = reads.folders(source.account).sortedBy { it.name }
        val binding = mailCacheBinding(owner)
        val hidden = reads.hiddenFolders(source.account)
        val destinations = folders.filter { it.id != source.folder }.map {
            MoveDestination(
                it.copy(hidden = it.id in hidden),
                reads.folderBinding(source.account, it.id) == binding,
                reads.uidValidity(source.account, it.id),
            )
        }
        val selected = if (folders.any { it.id == source.folder } &&
            reads.isPresent(source.account, source.folder, source.uid)
        ) {
            MoveSource(
                source,
                reads.subject(source.account, source.folder, source.uid).orEmpty(),
                origins.binding(source.account, source.folder, source.uid) == binding,
                reads.uidValidity(source.account, source.folder),
            )
        } else {
            null
        }
        return MoveOverview(selected, destinations, history, roles.read(owner))
    }

    override fun verify(source: MailMessageKey, operation: MailOperation) {
        sessions.open(source.account, operation).use { it.downloadMessage(source.folder, source.uid) }
    }

    override fun syncDestination(source: MailMessageKey, target: String, operation: MailOperation) {
        require(target != source.folder)
        sessions.open(source.account, operation).use { it.sync(target) }
    }

    override fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?) {
        val owner = checkNotNull(accounts.findById(source.account))
        accounts.withCurrentAccount(owner) { roles.configure(owner, role, target) }
    }

    override fun enqueue(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        acknowledgeDuplicateRisk: Boolean,
    ): MailMove {
        require(kind == MailMoveKind.MOVE || role == null)
        val owner = checkNotNull(accounts.findById(source.account))
        var queued: MailMove? = null
        accounts.withCurrentAccount(owner) {
            queued = synchronized(database) {
                if (role != null) check(roles.read(owner)[role] == target)
                moves.enqueue(source, target, kind, acknowledgeDuplicateRisk)
            }
        }
        return checkNotNull(queued)
    }
    override fun submit(move: MailMove, operation: MailOperation, acknowledgeDuplicateRisk: Boolean) =
        runner.run(move, operation, acknowledgeDuplicateRisk)

    /** Reconciliation never submits another move, including for UNKNOWN outcomes. */
    override fun reconcile(move: MailMove, operation: MailOperation): Boolean {
        check(moves.get(move.account, move.id) == move)
        check(mailCacheBinding(checkNotNull(accounts.findById(move.account))) == move.binding)
        var complete = true
        sessions.open(move.account, operation).use { session ->
            listOf(move.source, move.target).forEach { folder ->
                operation.ensureActive()
                try {
                    session.sync(folder)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    complete = false
                }
            }
        }
        operation.ensureActive()
        if (move.state == MailMoveState.COMPLETE && payloads.info(move.account, move.id) != null) {
            reads.uids(move.account, move.target).forEach { uid ->
                if (payloads.info(move.account, move.id) != null) {
                    runCatching { payloads.releaseAfterDestinationCache(move, uid) }
                }
            }
        }
        return complete
    }

    override fun cancelQueued(move: MailMove) = moves.cancelQueued(move)
    override fun retained(move: MailMove, offset: Long) = payloads.page(move.account, move.id, offset)
}
