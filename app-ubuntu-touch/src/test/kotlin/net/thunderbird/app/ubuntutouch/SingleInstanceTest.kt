package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A second start against a running instance: hand over, exit, open nothing. */
class SingleInstanceTest {
    @get:Rule val directory = TemporaryFolder()

    private val holderMain = InstanceHolderMain::class.java.name
    private val log = mutableListOf<String>()

    @Test
    fun `a second start hands its links to the running instance over D-Bus and opens no store`() {
        val bus = directory.newFolder("bus")
        val data = directory.newFolder("data")
        onPrivateBus(bus) { address ->
            ChildJvm.start(holderMain, listOf(data.path, address)).use { running ->
                running.awaitLine("READY")
                val account = AccountIdFactory.create()
                var opened = false

                val testSubject = startSingleInstance(
                    data.toPath(),
                    listOf("mailto:a@example.test?subject=Hi", "mail-demo://outbox/$account"),
                    DbusInstanceHandOver { connectBus(address) },
                    log::add,
                ) { opened = true }

                assertThat(testSubject).isEqualTo(SecondStart.HANDED_OVER)
                assertThat(opened).isFalse()
                assertThat(running.awaitLine("LINK")).isEqualTo("LINK AppLink.Compose(redacted)")
                assertThat(running.awaitLine("LINK")).isEqualTo("LINK ${AppLink.Outbox(account)}")
                assertThat(log.single()).contains("handed 2 link(s)")
            }
        }
    }

    @Test
    fun `a second start whose hand-over fails exits without opening a store`() {
        ChildJvm.start(holderMain, listOf(directory.root.path)).use { running ->
            running.awaitLine("READY")
            // The holder has no link service, so its record names no address to call.
            val calls = mutableListOf<InstanceOwner>()
            var opened = false
            val refusing = InstanceHandOver { owner, _ ->
                calls += owner
                error("ServiceUnknown")
            }

            val withoutService = startSingleInstance(directory.root.toPath(), emptyList(), refusing, log::add) {
                opened = true
            }

            assertThat(withoutService).isEqualTo(SecondStart.NOT_HANDED_OVER)
            assertThat(opened).isFalse()
            assertThat(calls).isEmpty()
            assertThat(log.single()).contains("exiting without opening the stores")
        }
    }

    @Test
    fun `a hand-over the running instance does not take still exits without opening a store`() {
        val bus = directory.newFolder("bus")
        val data = directory.newFolder("data")
        onPrivateBus(bus) { address ->
            ChildJvm.start(holderMain, listOf(data.path, address)).use { running ->
                running.awaitLine("READY")
                val calls = mutableListOf<List<String>>()
                var opened = false

                val testSubject = startSingleInstance(
                    data.toPath(),
                    listOf("mailto:a@example.test"),
                    { _, links ->
                        calls += links
                        error("AccessDenied")
                    },
                    log::add,
                ) { opened = true }

                assertThat(testSubject).isEqualTo(SecondStart.NOT_HANDED_OVER)
                assertThat(opened).isFalse()
                assertThat(calls).isEqualTo(listOf(listOf("mailto:a@example.test")))
                assertThat(log.last()).contains("exiting without opening the stores")
            }
        }
    }

    @Test
    fun `the first start takes the lock and runs without handing anything over`() {
        var handedOver = false
        var lock: InstanceLock? = null

        val testSubject = startSingleInstance(
            directory.root.toPath(),
            emptyList(),
            { _, _ -> true.also { handedOver = true } },
            log::add,
        ) { lock = it }

        assertThat(testSubject).isNull()
        assertThat(lock).isNotNull()
        assertThat(handedOver).isFalse()
        assertThat(lock?.owner?.pid == ProcessHandle.current().pid()).isTrue()
        lock?.close()
    }
}
