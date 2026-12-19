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
    /**
     * Files [source] into [target] on Thunderbird's own controller: applied to the cache at once and queued as its
     * pending command, then sent when there is a connection. The journal only shows what an earlier version left.
     */
    fun file(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        operation: MailOperation,
    ): RefileResult

    fun overview(source: MailMessageKey?): MoveOverview
    fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?)
    fun cancelQueued(move: MailMove)
    fun retained(move: MailMove, offset: Long): MailSourcePage
}

/** Blocking foreground operations. Merely opening history or selecting a destination never contacts a server. */
internal class PersistentMailMoveOperations(
    private val database: MailDatabase,
    private val accounts: UtAccountManager,
    private val stores: UtMessageStoreProvider,
    private val engine: UtSharedSync,
) : MailMoveOperations {
    private val migration = LegacyWriteMigration(database, stores, engine)

    private val moves = MailMoveStore(database, stores)
    private val payloads = MailMovePayloadStore(database, stores)
    private val reads = StoreMailReads(stores)
    private val roles = MailFolderRoleStore(database, stores)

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
        val hidden = reads.hiddenFolders(source.account)
        // The controller needs no session binding: a folder in the cache is a folder it can file into.
        val destinations = folders.filter { it.id != source.folder }.map {
            MoveDestination(
                it.copy(hidden = it.id in hidden),
                true,
                reads.uidValidity(source.account, it.id),
            )
        }
        val selected = if (folders.any { it.id == source.folder } &&
            reads.isPresent(source.account, source.folder, source.uid)
        ) {
            MoveSource(
                source,
                reads.subject(source.account, source.folder, source.uid).orEmpty(),
                true,
                reads.uidValidity(source.account, source.folder),
            )
        } else {
            null
        }
        return MoveOverview(selected, destinations, history, roles.read(owner))
    }

    override fun file(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        operation: MailOperation,
    ): RefileResult {
        require(kind == MailMoveKind.MOVE || role == null)
        val owner = checkNotNull(accounts.findById(source.account))
        migration.migrate(source.account)
        if (role != null) check(roles.read(owner)[role] == target) { "Folder role changed" }
        when (kind) {
            MailMoveKind.COPY -> engine.copy(source.account, source.folder, listOf(source.uid), target)

            MailMoveKind.MOVE ->
                engine.refile(source.account, source.folder, listOf(source.uid), role.refileKind(), target)
        }
        operation.ensureActive()
        val sent = try {
            engine.sendQueued(source.account, listOf(source.folder, target), operation)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
            false
        }
        return if (sent) RefileResult(moved = 1) else RefileResult(pending = 1, engineQueued = true)
    }

    override fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?) {
        val owner = checkNotNull(accounts.findById(source.account))
        accounts.withCurrentAccount(owner) { roles.configure(owner, role, target) }
    }

    override fun cancelQueued(move: MailMove) = moves.cancelQueued(move)
    override fun retained(move: MailMove, offset: Long) = payloads.page(move.account, move.id, offset)
}

internal fun MailFolderRole?.refileKind(): RefileKind = when (this) {
    MailFolderRole.TRASH -> RefileKind.DELETE
    MailFolderRole.ARCHIVE -> RefileKind.ARCHIVE
    MailFolderRole.SPAM -> RefileKind.SPAM
    else -> RefileKind.MOVE
}
