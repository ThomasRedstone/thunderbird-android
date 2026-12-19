package net.thunderbird.app.ubuntutouch.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailMove
import net.thunderbird.app.ubuntutouch.MailMoveKind
import net.thunderbird.app.ubuntutouch.MailMoveOperations
import net.thunderbird.app.ubuntutouch.MailMoveState
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.MailSourcePage
import net.thunderbird.app.ubuntutouch.MoveOverview
import net.thunderbird.app.ubuntutouch.forCopyReview
import net.thunderbird.app.ubuntutouch.needsCopyReview
import net.thunderbird.app.ubuntutouch.refileKind
import net.thunderbird.core.ui.contract.mvi.BaseViewModel
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.picker.RecentFolders

internal data class MailMoveUiState(
    val overview: MoveOverview = MoveOverview(),
    val request: MailMessageKey? = null,
    val role: MailFolderRole? = null,
    val target: String? = null,
    val selected: MailMove? = null,
    val page: MailSourcePage? = null,
    val busy: Boolean = false,
    val canCancel: Boolean = false,
    val cancelling: Boolean = false,
    val confirmRetry: Boolean = false,
    val notice: String? = null,
    val kind: MailMoveKind = MailMoveKind.MOVE,
    val confirmCopyAgain: Boolean = false,
    /** Moves and copies run on Thunderbird's controller, so there is no queue to review before they start. */
    val shared: Boolean = false,
    /** Folders last chosen as a destination for this account, newest first. */
    val recent: List<String> = emptyList(),
) {
    override fun toString(): String = "MailMoveUiState(redacted)"
}

internal sealed interface MailMoveEvent {
    data class Open(
        val source: MailMessageKey? = null,
        val role: MailFolderRole? = null,
        val kind: MailMoveKind = MailMoveKind.MOVE,
    ) : MailMoveEvent {
        init {
            require(kind == MailMoveKind.MOVE || role == null)
        }
    }
    data class Target(val folder: String) : MailMoveEvent {
        override fun toString(): String = "MailMoveEvent.Target(redacted)"
    }
    data class Select(val move: MailMove) : MailMoveEvent
    data class Source(val offset: Long = 0) : MailMoveEvent
    data object Verify : MailMoveEvent
    data object SyncDestination : MailMoveEvent
    data object ConfigureRole : MailMoveEvent
    data object ClearRole : MailMoveEvent
    data object ReviewCopyAgain : MailMoveEvent
    data object ConfirmCopyAgain : MailMoveEvent
    data object KeepCopies : MailMoveEvent
    data object Queue : MailMoveEvent
    data object Submit : MailMoveEvent
    data object Reconcile : MailMoveEvent
    data object ReviewRetry : MailMoveEvent
    data object ConfirmRetry : MailMoveEvent
    data object Keep : MailMoveEvent
    data object CancelQueued : MailMoveEvent
    data object Cancel : MailMoveEvent
    data object Back : MailMoveEvent
}

/** Single app owner; all writes are journaled and no init/background handler replays a move. */
internal class MailMoveViewModel(
    private val operations: MailMoveOperations,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) : BaseViewModel<MailMoveUiState, MailMoveEvent, Nothing>(initialState = MailMoveUiState()),
    AutoCloseable {
    private var uiState: MailMoveUiState
        get() = state.value
        set(value) = updateState { value }
    private var active: MailOperation? = null
    private val recents = RecentFolders<AccountId, String>()

    override fun event(event: MailMoveEvent) {
        val current = state.value
        if (event == MailMoveEvent.Cancel) {
            background()
            return
        }
        if (current.busy) return
        val reviewed = current.forCopyReview(event)
        if (reviewed != null) {
            uiState = reviewed
        } else {
            when (event) {
                is MailMoveEvent.Target -> {
                    require(current.overview.destinations.any { it.folder.id == event.folder })
                    uiState = current.copy(
                        target = event.folder,
                        confirmRetry = false,
                        confirmCopyAgain = false,
                    )
                }

                MailMoveEvent.ReviewRetry -> if (current.selected?.state == MailMoveState.UNKNOWN) {
                    uiState = current.copy(confirmRetry = true)
                }

                MailMoveEvent.Keep -> uiState = current.copy(confirmRetry = false)

                MailMoveEvent.Back -> uiState = current.copy(
                    page = null,
                    selected = current.page?.let { current.selected },
                    confirmRetry = false,
                    confirmCopyAgain = false,
                )

                else -> perform(event, current)
            }
        }
    }

    private fun perform(event: MailMoveEvent, initial: MailMoveUiState) {
        val network = event in NETWORK_EVENTS || (operations.shared && event.files())
        val operation = if (network) MailOperation() else null
        active = operation
        uiState =
            initial.copy(
                busy = true,
                canCancel = network,
                confirmRetry = false,
                confirmCopyAgain = false,
                notice = null,
            )
        scope.launch {
            try {
                uiState = withContext(Dispatchers.IO) { execute(event, initial, operation) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val recovered = withContext(Dispatchers.IO) { runCatching { refresh(initial) }.getOrDefault(initial) }
                uiState =
                    recovered.copy(
                        busy = false,
                        canCancel = false,
                        cancelling = false,
                        confirmRetry = false,
                        confirmCopyAgain = false,
                        notice = "Unable to complete message operation. Review the saved state before retrying.",
                    )
            } finally {
                active = null
            }
        }
    }

    private fun execute(event: MailMoveEvent, initial: MailMoveUiState, operation: MailOperation?): MailMoveUiState {
        val prepared = initial.copy(page = null, confirmRetry = false, confirmCopyAgain = false, notice = null)
        val next = when (event) {
            is MailMoveEvent.Open -> MailMoveUiState(request = event.source, role = event.role, kind = event.kind)

            is MailMoveEvent.Select -> {
                require(initial.overview.history.any { it.move == event.move })
                prepared.copy(selected = event.move)
            }

            is MailMoveEvent.Source -> return prepared.copy(
                page = operations.retained(checkNotNull(initial.selected), event.offset),
                busy = false,
                canCancel = false,
            )

            MailMoveEvent.ConfigureRole, MailMoveEvent.ClearRole -> {
                operations.configureRole(
                    checkNotNull(initial.request),
                    checkNotNull(initial.role),
                    if (event == MailMoveEvent.ClearRole) null else checkNotNull(initial.target),
                )
                prepared
            }

            MailMoveEvent.Queue, MailMoveEvent.ConfirmCopyAgain -> if (operations.shared) {
                file(initial, event == MailMoveEvent.ConfirmCopyAgain, checkNotNull(operation))
            } else {
                prepared.copy(selected = queue(initial, event == MailMoveEvent.ConfirmCopyAgain))
            }

            MailMoveEvent.CancelQueued -> {
                operations.cancelQueued(checkNotNull(initial.selected))
                prepared.copy(selected = null)
            }

            else -> networkAction(event, initial, checkNotNull(operation))
        }
        return refresh(next)
    }

    /** Shared engine: the controller applies the move or copy locally at once and queues it as a pending command. */
    private fun file(initial: MailMoveUiState, anotherCopy: Boolean, operation: MailOperation): MailMoveUiState {
        check(initial.overview.source != null)
        check(initial.overview.destinations.any { it.folder.id == initial.target && it.ready })
        if (anotherCopy) check(initial.confirmCopyAgain && initial.needsCopyReview())
        val result = operations.file(
            checkNotNull(initial.request),
            checkNotNull(initial.target),
            initial.role,
            initial.kind,
            operation,
        )
        val title = if (initial.kind == MailMoveKind.COPY) "Copied" else initial.role.refileKind().title
        recents.add(checkNotNull(initial.request).account, checkNotNull(initial.target))
        return MailMoveUiState(shared = true, kind = initial.kind, notice = result.notice(title))
    }

    private fun queue(initial: MailMoveUiState, anotherCopy: Boolean): MailMove {
        check(initial.overview.source?.verified == true)
        check(initial.overview.destinations.any { it.folder.id == initial.target && it.ready })
        if (anotherCopy) check(initial.confirmCopyAgain && initial.needsCopyReview())
        return operations.enqueue(
            checkNotNull(initial.request),
            checkNotNull(initial.target),
            initial.role,
            initial.kind,
            anotherCopy,
        ).also { recents.add(it.account, it.target) }
    }

    private fun networkAction(
        event: MailMoveEvent,
        initial: MailMoveUiState,
        operation: MailOperation,
    ): MailMoveUiState {
        var prepared = initial.copy(page = null, confirmRetry = false, confirmCopyAgain = false, notice = null)
        when (event) {
            MailMoveEvent.Verify -> operations.verify(checkNotNull(initial.request), operation)

            MailMoveEvent.SyncDestination -> operations.syncDestination(
                checkNotNull(initial.request),
                checkNotNull(initial.target),
                operation,
            )

            MailMoveEvent.Submit, MailMoveEvent.ConfirmRetry -> {
                if (event == MailMoveEvent.ConfirmRetry) check(initial.confirmRetry)
                prepared = prepared.copy(
                    selected = operations.submit(
                        checkNotNull(initial.selected),
                        operation,
                        event == MailMoveEvent.ConfirmRetry,
                    ),
                )
            }

            MailMoveEvent.Reconcile -> {
                val synced = operations.reconcile(checkNotNull(initial.selected), operation)
                prepared = prepared.copy(
                    notice = if (synced) {
                        "Folder sync completed. Unknown operations still require review."
                    } else {
                        "Some folders could not sync; any available retained copy is kept."
                    },
                )
            }

            else -> Unit
        }
        return prepared
    }

    private fun refresh(initial: MailMoveUiState): MailMoveUiState {
        val overview = operations.overview(initial.request)
        val selected = initial.selected?.let { old ->
            overview.history.find {
                it.move.id == old.id &&
                    it.move.account == old.account
            }?.move
        }
        return initial.copy(
            shared = operations.shared,
            recent = initial.request?.let { recents.get(it.account) }.orEmpty(),
            overview = overview,
            target = initial.target ?: initial.role?.let { overview.roles[it] },
            selected = selected,
            busy = false,
            canCancel = false,
            cancelling = false,
            confirmRetry = false,
            confirmCopyAgain = false,
        )
    }

    fun background() {
        active?.cancelIn(scope)
        if (active != null) uiState = state.value.copy(cancelling = true)
    }
    suspend fun flushForClose(): Boolean {
        background()
        state.first { !it.busy }
        return true
    }
    override fun close() {
        active?.cancelIn(scope)
        scope.cancel()
    }
}

private fun MailMoveEvent.files() = this == MailMoveEvent.Queue || this == MailMoveEvent.ConfirmCopyAgain

private val NETWORK_EVENTS = setOf(
    MailMoveEvent.Verify,
    MailMoveEvent.SyncDestination,
    MailMoveEvent.Submit,
    MailMoveEvent.ConfirmRetry,
    MailMoveEvent.Reconcile,
)
