package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailMove
import net.thunderbird.app.ubuntutouch.MailMoveKind
import net.thunderbird.app.ubuntutouch.MailMoveOperations
import net.thunderbird.app.ubuntutouch.MailMoveState
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.MailSourcePage
import net.thunderbird.app.ubuntutouch.MoveDestination
import net.thunderbird.app.ubuntutouch.MoveOverview
import net.thunderbird.app.ubuntutouch.MoveSource
import net.thunderbird.app.ubuntutouch.MoveView
import net.thunderbird.app.ubuntutouch.RefileResult
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class MailMoveSharedViewModelTest {
    @Test
    fun `on the shared engine the choice files at once and nothing is queued in the journal`() = runTest {
        val operations = SharedMoveFixture()
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key))
        val opened = testSubject.state.first { !it.busy }
        assertThat(opened.shared).isTrue()
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.Queue)
        val done = testSubject.state.first { !it.busy && it.notice != null }

        assertThat(operations.filed).isEqualTo(listOf(Triple("Archive", null, MailMoveKind.MOVE)))
        assertThat(done.notice).isEqualTo("Moved 1 message.")
        assertThat(done.request).isNull()
        assertThat(done.target).isNull()
    }

    @Test
    fun `the folder just filed to is offered first next time`() = runTest {
        val operations = SharedMoveFixture()
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key))
        assertThat(testSubject.state.first { !it.busy }.recent).isEmpty()
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.Queue)
        testSubject.state.first { !it.busy && it.notice != null }
        testSubject.event(MailMoveEvent.Open(operations.key))

        assertThat(testSubject.state.first { !it.busy && it.request != null }.recent).containsExactly("Archive")
    }

    @Test
    fun `a copy is filed as a copy and reported as copied`() = runTest {
        val operations = SharedMoveFixture()
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key, kind = MailMoveKind.COPY))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.Queue)
        val done = testSubject.state.first { !it.busy && it.notice != null }

        assertThat(operations.filed).isEqualTo(listOf(Triple("Archive", null, MailMoveKind.COPY)))
        assertThat(done.notice).isEqualTo("Copied 1 message.")
    }

    @Test
    fun `a command the server has not taken yet is reported as queued with the engine`() = runTest {
        val operations = SharedMoveFixture().apply { result = RefileResult(pending = 1, engineQueued = true) }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.Queue)
        val done = testSubject.state.first { !it.busy && it.notice != null }

        assertThat(done.notice).isEqualTo("Moved 0 messages. 1 are queued and will be sent on the next sync.")
    }

    @Test
    fun `a configured Trash role files as a delete through the controller`() = runTest {
        val operations = SharedMoveFixture().apply { roles[MailFolderRole.TRASH] = "Archive" }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key, MailFolderRole.TRASH))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Queue)
        val done = testSubject.state.first { !it.busy && it.notice != null }

        assertThat(operations.filed).isEqualTo(listOf(Triple("Archive", MailFolderRole.TRASH, MailMoveKind.MOVE)))
        assertThat(done.notice).isEqualTo("Deleted 1 message.")
    }

    @Test
    fun `journal entries left by an earlier session stay visible for review`() = runTest {
        val left = MailMove(
            "left", AccountIdFactory.create(), "INBOX", "9", "Archive", 1, 2,
            MailMoveState.UNKNOWN, 1, true, "binding",
        )
        val operations = SharedMoveFixture().apply { history = listOf(left) }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open())
        val opened = testSubject.state.first { !it.busy }

        assertThat(opened.overview.history.map { it.move }).isEqualTo(listOf(left))
        testSubject.event(MailMoveEvent.Select(left))
        assertThat(testSubject.state.first { !it.busy }.selected).isEqualTo(left)
    }
}

private class SharedMoveFixture : MailMoveOperations {
    val key = MailMessageKey(AccountIdFactory.create(), "INBOX", "1")
    val roles = mutableMapOf<MailFolderRole, String>()
    val filed = mutableListOf<Triple<String, MailFolderRole?, MailMoveKind>>()
    var result = RefileResult(moved = 1)
    var history = emptyList<MailMove>()

    override val shared = true

    override fun file(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        operation: MailOperation,
    ): RefileResult {
        filed += Triple(target, role, kind)
        return result
    }

    override fun overview(source: MailMessageKey?) = MoveOverview(
        source?.let { MoveSource(it, "Fixture", true, 1) },
        listOf(MoveDestination(MailFolder("Archive", "Archive"), true, 2)),
        history.map { MoveView(it, null, true) },
        roles.toMap(),
    )

    override fun verify(source: MailMessageKey, operation: MailOperation) = error("not needed")
    override fun syncDestination(source: MailMessageKey, target: String, operation: MailOperation) =
        error("not needed")
    override fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?) = error("not needed")
    override fun enqueue(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        acknowledgeDuplicateRisk: Boolean,
    ): MailMove = error("The journal is not used on the shared engine")
    override fun submit(move: MailMove, operation: MailOperation, acknowledgeDuplicateRisk: Boolean): MailMove =
        error("not needed")
    override fun reconcile(move: MailMove, operation: MailOperation) = true
    override fun cancelQueued(move: MailMove) = Unit
    override fun retained(move: MailMove, offset: Long) = MailSourcePage(0, 7, true, "Fixture".toByteArray())
}
