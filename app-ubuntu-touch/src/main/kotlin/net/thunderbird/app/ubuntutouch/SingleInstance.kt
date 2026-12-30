package net.thunderbird.app.ubuntutouch

import java.nio.file.Path
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.types.Variant

/** Hands a start's links (or, with none, an activation) to the instance that holds the data directory. */
internal fun interface InstanceHandOver {
    /** True when the running instance took the call. */
    fun handOver(owner: InstanceOwner, links: List<String>): Boolean
}

/** How [startSingleInstance] ended when this process did not become the instance. */
internal enum class SecondStart(val exitCode: Int) {
    /** Another instance runs and has this start's links: exit quietly. */
    HANDED_OVER(0),

    /** Another instance runs and could not be reached: exit without opening anything. */
    NOT_HANDED_OVER(ALREADY_RUNNING_EXIT_CODE),
}

internal const val ALREADY_RUNNING_EXIT_CODE = 3

private const val OWNER_RECORD_WAIT_MS = 3000L
private const val OWNER_RECORD_POLL_MS = 100L

/**
 * Start-up's first claim on the data directory, before any store is opened. The process that gets the lock runs
 * [start] with it, and only that process opens stores (every store is built inside [start]). Any other start hands
 * [links] over to the holder and returns without calling [start]. The lock decides; the holder's record only says
 * where to call.
 *
 * Between taking the lock and publishing its bus address the holder's record has no address yet, so a start that
 * finds one waits up to [OWNER_RECORD_WAIT_MS] for it before giving up.
 */
internal fun startSingleInstance(
    directory: Path,
    links: List<String>,
    handOver: InstanceHandOver,
    log: (String) -> Unit,
    start: (InstanceLock) -> Unit,
): SecondStart? {
    val deadline = System.nanoTime() + OWNER_RECORD_WAIT_MS * NANOS_PER_MILLI
    var claim = InstanceLock.claim(directory)
    while (claim is InstanceLock.Claim.Held && !claim.owner.reachable() && System.nanoTime() < deadline) {
        Thread.sleep(OWNER_RECORD_POLL_MS)
        claim = InstanceLock.claim(directory)
    }
    return when (claim) {
        is InstanceLock.Claim.Acquired -> {
            start(claim.lock)
            null
        }

        is InstanceLock.Claim.Held -> {
            val owner = claim.owner
            if (owner != null && owner.reachable()) {
                handOverTo(owner, links, handOver, log)
            } else {
                log(
                    "Mail is already running (pid ${owner?.pid ?: "unknown"}) on $directory and has no link " +
                        "service to hand this start to; exiting without opening the stores.",
                )
                SecondStart.NOT_HANDED_OVER
            }
        }
    }
}

private fun InstanceOwner?.reachable(): Boolean = this?.busName != null && objectPath != null

@Suppress("TooGenericExceptionCaught") // Any failure of the call means the same: not handed over.
private fun handOverTo(
    owner: InstanceOwner,
    links: List<String>,
    handOver: InstanceHandOver,
    log: (String) -> Unit,
): SecondStart {
    val taken = try {
        handOver.handOver(owner, links)
    } catch (failure: Exception) {
        log("Hand-over to the running Mail (pid ${owner.pid}) failed: ${failure.javaClass.simpleName}")
        false
    }
    return if (taken) {
        log("Mail is already running (pid ${owner.pid}); handed ${links.size} link(s) to it and exiting.")
        SecondStart.HANDED_OVER
    } else {
        log(
            "Mail is already running (pid ${owner.pid}) but did not take this start's links; exiting without " +
                "opening the stores.",
        )
        SecondStart.NOT_HANDED_OVER
    }
}

/**
 * The hand-over over the running instance's own [DbusApplicationService]: `org.freedesktop.Application.Open` with the
 * links, or `Activate` without any, at the bus name and object path it published. These are the calls
 * lomiri-app-launch itself makes, so the running instance treats them exactly like a link from the url-dispatcher.
 */
internal class DbusInstanceHandOver(private val connect: () -> DBusConnection = ::sessionConnection) :
    InstanceHandOver {
    override fun handOver(owner: InstanceOwner, links: List<String>): Boolean {
        val bus = owner.busName
        val path = owner.objectPath
        if (bus == null || path == null) return false
        connect().use { connection ->
            val application = connection.getRemoteObject(bus, path, FreedesktopApplication::class.java)
            val platformData = emptyMap<String, Variant<*>>()
            if (links.isEmpty()) application.activate(platformData) else application.open(links, platformData)
        }
        return true
    }
}

private const val NANOS_PER_MILLI = 1_000_000L
