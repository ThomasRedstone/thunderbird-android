package net.thunderbird.app.ubuntutouch.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.thunderbird.app.ubuntutouch.MailFolder
import net.thunderbird.app.ubuntutouch.MailFolderRole
import net.thunderbird.app.ubuntutouch.MailMessageKey
import net.thunderbird.app.ubuntutouch.MailMove
import net.thunderbird.app.ubuntutouch.MailMoveKind
import net.thunderbird.app.ubuntutouch.MailMoveOperations
import net.thunderbird.app.ubuntutouch.MailMovePayloadInfo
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

class MailMoveViewModelTest {
    @Test
    fun `failed history recovery cannot restore an already consumed repeat copy confirmation`() = runTest {
        val operations = MoveUiFixture().apply {
            priorCopy = MailMove(
                "prior", key.account, key.folder, key.uid, "Archive", 1, 2,
                MailMoveState.COMPLETE, 1, false, "binding", MailMoveKind.COPY,
            )
        }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key, kind = MailMoveKind.COPY))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.ReviewCopyAgain)
        operations.failOverview = true
        testSubject.event(MailMoveEvent.ConfirmCopyAgain)
        val recovered = testSubject.state.first { !it.busy }
        assertThat(recovered.confirmCopyAgain).isFalse()
        assertThat(operations.queues).isEqualTo(1)
        testSubject.event(MailMoveEvent.ConfirmCopyAgain)
        testSubject.state.first { !it.busy }
        assertThat(operations.queues).isEqualTo(1)
    }

    @Test
    fun `another copy needs a fresh review and files COPY`() = runTest {
        val operations = MoveUiFixture().apply {
            priorCopy = MailMove(
                "prior", key.account, key.folder, key.uid, "Archive", 1, 2,
                MailMoveState.COMPLETE, 1, false, "binding", MailMoveKind.COPY,
            )
        }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key, kind = MailMoveKind.COPY))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.ReviewCopyAgain)
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.ConfirmCopyAgain)
        testSubject.state.first { !it.busy }
        assertThat(operations.queues).isEqualTo(0)
        testSubject.event(MailMoveEvent.ReviewCopyAgain)
        testSubject.event(MailMoveEvent.ConfirmCopyAgain)
        testSubject.state.first { !it.busy }
        assertThat(operations.lastKind).isEqualTo(MailMoveKind.COPY)
        assertThat(operations.queues).isEqualTo(1)
    }

    @Test
    fun `archive and trash require configured destinations and are not filed until configured`() = runTest {
        val operations = MoveUiFixture().apply {
        }
        val testSubject = MailMoveViewModel(operations, backgroundScope)
        testSubject.event(MailMoveEvent.Open(operations.key, MailFolderRole.TRASH))
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Target("Archive"))
        testSubject.event(MailMoveEvent.Queue)
        testSubject.state.first { !it.busy }
        assertThat(operations.queues).isEqualTo(0)
        testSubject.event(MailMoveEvent.ConfigureRole)
        testSubject.state.first { !it.busy }
        assertThat(operations.roles).isEqualTo(mapOf(MailFolderRole.TRASH to "Archive"))
        testSubject.event(MailMoveEvent.Queue)
        testSubject.state.first { !it.busy }
        assertThat(operations.queues).isEqualTo(1)
        testSubject.event(MailMoveEvent.Open(operations.key, MailFolderRole.TRASH))
        assertThat(testSubject.state.first { !it.busy }.target).isEqualTo("Archive")
        testSubject.event(MailMoveEvent.ClearRole)
        testSubject.state.first { !it.busy }
        testSubject.event(MailMoveEvent.Queue)
        testSubject.state.first { !it.busy }
        assertThat(operations.queues).isEqualTo(1)
    }
}

private class MoveUiFixture : MailMoveOperations {
    val key = MailMessageKey(AccountIdFactory.create(), "INBOX", "1")
    val roles = mutableMapOf<MailFolderRole, String>()
    var queues = 0
    var lastKind: MailMoveKind? = null
    var failOverview = false
    var priorCopy: MailMove? = null
    override fun file(
        source: MailMessageKey,
        target: String,
        role: MailFolderRole?,
        kind: MailMoveKind,
        operation: MailOperation,
    ): RefileResult {
        if (role != null) check(roles[role] == target)
        queues++
        lastKind = kind
        return RefileResult(moved = 1)
    }
    override fun overview(source: MailMessageKey?): MoveOverview {
        check(!failOverview) { "Controlled history failure" }
        return MoveOverview(
            source?.let { MoveSource(it, "Fixture", true, 1) },
            listOf(MoveDestination(MailFolder("Archive", "Archive"), true, 2)),
            listOfNotNull(priorCopy).map { MoveView(it, MailMovePayloadInfo(7, true, null), true) },
            roles.toMap(),
        )
    }
    override fun configureRole(source: MailMessageKey, role: MailFolderRole, target: String?) {
        if (target == null) roles.remove(role) else roles[role] = target
    }
    override fun cancelQueued(move: MailMove) = Unit
    override fun retained(move: MailMove, offset: Long) = MailSourcePage(0, 7, true, "Fixture".toByteArray())
}
