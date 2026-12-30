package net.thunderbird.app.ubuntutouch

import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * A child process that holds the data-directory lock like a running app: `<directory> [bus address]`. With a bus
 * address it also runs the link service there and publishes it, as Main does. Prints `READY <pid>` once it holds
 * the lock (or `BUSY` and exits when it cannot), then `LINK <link>` for every link handed to it, until killed.
 */
object InstanceHolderMain {
    private const val APP_ID = "mail-demo.thomasredstone_mail-demo_0.1.90"
    private const val POLL_MS = 20L

    @JvmStatic
    fun main(args: Array<String>) {
        val claim = InstanceLock.claim(Path.of(args[0]))
        if (claim !is InstanceLock.Claim.Acquired) {
            println("BUSY")
            exitProcess(1)
        }
        val lock = claim.lock
        val inbox = AppLinkInbox()
        val service = args.getOrNull(1)?.let { address ->
            DbusApplicationService(APP_ID, inbox) { connectBus(address) }
        }
        service?.let {
            lock.publish(lock.owner.copy(busName = it.busName, objectPath = applicationObjectPath(APP_ID)))
        }
        println("READY ${ProcessHandle.current().pid()}")
        while (true) {
            inbox.take().forEach { println("LINK $it") }
            Thread.sleep(POLL_MS)
        }
    }
}
