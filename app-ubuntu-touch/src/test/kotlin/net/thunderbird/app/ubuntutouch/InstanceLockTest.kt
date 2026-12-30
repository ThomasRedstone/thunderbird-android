package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import java.nio.file.Files
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The data-directory lock across real processes: the kernel, not the pid in the file, decides. */
class InstanceLockTest {
    @get:Rule val directory = TemporaryFolder()

    private val holderMain = InstanceHolderMain::class.java.name

    @Test
    fun `a second claim fails while another process holds the lock`() {
        ChildJvm.start(holderMain, listOf(directory.root.path)).use { holder ->
            holder.awaitLine("READY")

            val testSubject = InstanceLock.claim(directory.root.toPath())

            assertThat(testSubject).isInstanceOf(InstanceLock.Claim.Held::class)
            assertThat((testSubject as InstanceLock.Claim.Held).owner?.pid).isEqualTo(holder.pid)
        }
    }

    @Test
    fun `a second claim in the holding process neither takes the lock nor drops it`() {
        val first = InstanceLock.claim(directory.root.toPath()) as InstanceLock.Claim.Acquired
        first.lock.use {
            val testSubject = InstanceLock.claim(directory.root.toPath())

            assertThat(testSubject).isInstanceOf(InstanceLock.Claim.Held::class)
            ChildJvm.start(holderMain, listOf(directory.root.path)).use { other -> other.awaitLine("BUSY") }
        }
    }

    @Test
    fun `the lock is free once its holder is killed with SIGKILL, whatever pid the file still names`() {
        val holder = ChildJvm.start(holderMain, listOf(directory.root.path))
        holder.awaitLine("READY")
        holder.kill()
        val record = directory.root.toPath().resolve(INSTANCE_LOCK_FILE)
        assertThat(InstanceOwner.decode(Files.readString(record))?.pid).isEqualTo(holder.pid)

        val testSubject = InstanceLock.claim(directory.root.toPath())

        assertThat(testSubject).isInstanceOf(InstanceLock.Claim.Acquired::class)
        (testSubject as InstanceLock.Claim.Acquired).lock.close()
    }

    @Test
    fun `the holder record is written for the next start and read back`() {
        val owner = InstanceOwner(42, ":1.7", "/mail_2ddemo")

        assertThat(InstanceOwner.decode(owner.encode())).isEqualTo(owner)
        assertThat(InstanceOwner.decode("")).isNull()
        assertThat(InstanceOwner.decode("pid=not-a-number\n")).isNull()
    }
}
