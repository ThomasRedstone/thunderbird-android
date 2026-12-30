package net.thunderbird.app.ubuntutouch

import com.sun.security.auth.module.UnixSystem
import java.io.File
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder

/** A second JVM on the test classpath, for behaviour that only shows across processes (file locks, signals). */
internal class ChildJvm private constructor(val process: Process) : AutoCloseable {
    private val lines = LinkedBlockingQueue<String>()
    private val errors = StringBuffer()

    private val stdoutReader = thread(isDaemon = true, name = "child-stdout") {
        process.inputStream.bufferedReader().forEachLine { lines.put(it) }
    }
    private val stderrReader = thread(isDaemon = true, name = "child-stderr") {
        process.errorStream.bufferedReader().forEachLine { errors.append(it).append('\n') }
    }

    val pid: Long get() = process.pid()

    /** Everything the child wrote to stderr so far. */
    val stderr: String get() = errors.toString()

    /** The next stdout line starting with [prefix]; fails after [timeoutSeconds]. */
    fun awaitLine(prefix: String, timeoutSeconds: Long = 30): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (true) {
            val left = deadline - System.nanoTime()
            check(left > 0) { "Child printed no \"$prefix\" line; stderr:\n$stderr" }
            val line = lines.poll(left, TimeUnit.NANOSECONDS) ?: continue
            if (line.startsWith(prefix)) return line
        }
    }

    /**
     * Sends SIGTERM by pid (Process.destroy would also close the child's pipes and lose what it prints on the way
     * out) and waits for it to exit and for its output to be read. True when it exited in time.
     */
    fun terminate(timeoutSeconds: Long = 30): Boolean {
        check(ProcessBuilder("kill", "-TERM", process.pid().toString()).start().waitFor() == 0)
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) return false
        stdoutReader.join(TimeUnit.SECONDS.toMillis(timeoutSeconds))
        stderrReader.join(TimeUnit.SECONDS.toMillis(timeoutSeconds))
        return true
    }

    /** Ends the child with SIGKILL, as kill -9 would, and waits for it to be gone. */
    fun kill() {
        process.destroyForcibly()
        check(process.waitFor(30, TimeUnit.SECONDS)) { "Child ${process.pid()} did not die" }
    }

    override fun close() {
        if (process.isAlive) kill()
    }

    companion object {
        fun javaExecutable(): String = Path.of(System.getProperty("java.home"), "bin", "java").toString()

        /** Runs [mainClass] (a class name on the test classpath) with [args]. */
        fun start(
            mainClass: String,
            args: List<String>,
            java: String = javaExecutable(),
            workingDirectory: File? = null,
            environment: Map<String, String> = emptyMap(),
            jvmArgs: List<String> = emptyList(),
            classpath: String = System.getProperty("java.class.path"),
        ): ChildJvm {
            val command = listOf(java, "-Djava.awt.headless=true") + jvmArgs +
                listOf("-cp", classpath) +
                mainClass + args
            val builder = ProcessBuilder(command)
            workingDirectory?.let(builder::directory)
            builder.environment().putAll(environment)
            return ChildJvm(builder.start())
        }
    }
}

/** A private session bus (dbus-daemon) for the length of [block], given its address. */
internal fun onPrivateBus(directory: File, block: (String) -> Unit) {
    val socket = directory.toPath().resolve("bus")
    val daemon = ProcessBuilder(
        "dbus-daemon",
        "--session",
        "--nofork",
        "--print-address=1",
        "--address=unix:path=$socket",
    ).redirectError(directory.resolve("daemon.log")).start()
    try {
        block(checkNotNull(daemon.inputStream.bufferedReader().readLine()))
    } finally {
        daemon.destroy()
        if (!daemon.waitFor(5, TimeUnit.SECONDS)) daemon.destroyForcibly()
    }
}

internal fun connectBus(address: String): DBusConnection {
    val builder = DBusConnectionBuilder.forAddress(address).withShared(false)
    builder.transportConfig().configureSasl().withSaslUid(UnixSystem().uid)
    return builder.build()
}
