package net.thunderbird.app.ubuntutouch

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** The lock file in the data directory; packaging/stop-running.sh reads the same name. */
internal const val INSTANCE_LOCK_FILE = "instance.lock"

private const val PID = "pid"
private const val BUS = "bus"
private const val PATH = "path"

/**
 * Who holds the data directory, as the holder wrote it into the lock file: its pid (for the install step's
 * stop-running.sh) and where its [DbusApplicationService] listens (for the hand-over). It is only an address book:
 * whether another instance runs is decided by the lock alone, never by this record.
 */
internal data class InstanceOwner(val pid: Long, val busName: String? = null, val objectPath: String? = null) {
    fun encode(): String = buildString {
        append("$PID=$pid\n")
        busName?.let { append("$BUS=$it\n") }
        objectPath?.let { append("$PATH=$it\n") }
    }

    companion object {
        /** Null when the record is missing, partly written or not ours. */
        fun decode(text: String): InstanceOwner? {
            val fields = text.lines().mapNotNull { line ->
                line.indexOf('=').takeIf { it > 0 }?.let { line.substring(0, it) to line.substring(it + 1) }
            }.toMap()
            val pid = fields[PID]?.toLongOrNull() ?: return null
            return InstanceOwner(pid, fields[BUS]?.takeIf { it.isNotBlank() }, fields[PATH]?.takeIf { it.isNotBlank() })
        }
    }
}

/**
 * The single-instance lock on the data directory: an OS file lock (fcntl) on [INSTANCE_LOCK_FILE]. The kernel drops it
 * when the holder's process ends, however it ends (kill -9 included), so a stale lock file never blocks a start.
 *
 * The lock is held through one channel for the life of the process. POSIX locks belong to the process and closing any
 * other descriptor of the file would drop them, so this process never opens the lock file a second time while it
 * holds it (see [held]).
 */
internal class InstanceLock private constructor(
    private val key: Path,
    private val channel: FileChannel,
    private val lock: FileLock,
) : AutoCloseable {
    @Volatile
    var owner: InstanceOwner = InstanceOwner(ProcessHandle.current().pid())
        private set

    /** Writes [owner] into the lock file for the next start and for stop-running.sh. */
    @Synchronized
    fun publish(owner: InstanceOwner) {
        this.owner = owner
        val bytes = ByteBuffer.wrap(owner.encode().toByteArray(StandardCharsets.UTF_8))
        channel.truncate(0)
        var position = 0L
        while (bytes.hasRemaining()) position += channel.write(bytes, position)
        channel.force(false)
    }

    @Synchronized
    override fun close() {
        if (!channel.isOpen) return
        try {
            lock.release()
        } finally {
            channel.close()
            synchronized(held) { held.remove(key) }
        }
    }

    /** What a start found: the lock, or the record of the instance that holds it (null when unreadable). */
    sealed interface Claim {
        class Acquired(val lock: InstanceLock) : Claim
        data class Held(val owner: InstanceOwner?) : Claim
    }

    companion object {
        /** The locks this process holds, by lock file; a second claim in the same JVM never opens the file. */
        private val held = mutableMapOf<Path, InstanceLock>()

        /** Takes the lock on [directory] (which must exist), or reports the instance that has it. Never blocks. */
        @Throws(IOException::class)
        fun claim(directory: Path): Claim {
            val file = directory.resolve(INSTANCE_LOCK_FILE).toAbsolutePath().normalize()
            return synchronized(held) { held[file]?.let { Claim.Held(it.owner) } ?: claimUnheld(file) }
        }

        /** Caller holds the monitor on [held] and this process holds no lock on [file]. */
        private fun claimUnheld(file: Path): Claim {
            val channel = open(file)
            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            } catch (failure: IOException) {
                channel.close()
                throw failure
            }
            return if (lock == null) {
                // Another process holds it. Read its record through this descriptor, then close it: the locks
                // closing drops are this process's own, and it has none on this file.
                Claim.Held(channel.use { InstanceOwner.decode(readAll(it)) })
            } else {
                val instance = InstanceLock(file, channel, lock)
                held[file] = instance
                instance.publish(instance.owner)
                Claim.Acquired(instance)
            }
        }

        private fun open(file: Path): FileChannel {
            val options = setOf(StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
            val permissions = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
            return if (Files.exists(file)) {
                FileChannel.open(file, options)
            } else {
                FileChannel.open(file, options, permissions)
            }
        }

        private fun readAll(channel: FileChannel): String {
            val size = channel.size().coerceAtMost(MAX_RECORD_BYTES.toLong()).toInt()
            val buffer = ByteBuffer.allocate(size)
            while (buffer.hasRemaining() && channel.read(buffer, buffer.position().toLong()) > 0) Unit
            return String(buffer.array(), 0, buffer.position(), StandardCharsets.UTF_8)
        }

        private const val MAX_RECORD_BYTES = 4096
    }
}
