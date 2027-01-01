package net.thunderbird.app.ubuntutouch

import net.thunderbird.app.ubuntutouch.SyncDiagnosticLog.Companion.classChain

/**
 * The process and mail-check entries of the sync diagnostic log, so that a reading taken from the phone later shows
 * when the app stopped running and why, and whether mail checks ran, were skipped or were never scheduled:
 * - `exit cause=… rss=… up=…`: the JVM is exiting and can still write ([ExitCause]). A process killed with SIGKILL
 *   (or by the kernel's out-of-memory killer) writes nothing, so a log that ends without an exit entry, after an
 *   `alive` entry, was killed or frozen and never resumed.
 * - `alive rss=… heap=… foreground=… up=…`: every few minutes while the process runs; a frozen process writes none.
 * - `check-timer state=armed|none|cancelled acct=N …`: a timer started (with its period), was not started (and
 *   why), or was stopped (and why: the window left the foreground, the account was stopped or removed, a resume).
 * - `check phase=start|end|skipped acct=N …`: a scheduled check ran (its outcome, duration and the resident
 *   memory after it) or was skipped (and why).
 *
 * Accounts are numbered by their place in the account list (`acct=1` is the first), never named.
 */
internal object DiagnosticEntries {
    const val MIB = 1024L * 1024L

    fun SyncDiagnosticLog.exited(cause: ExitCause, residentMib: Long?, upSeconds: Long) =
        record("exit", "cause" to cause.label, "rss" to residentMib?.let { "${it}MiB" }, "up" to "${upSeconds}s")

    fun SyncDiagnosticLog.alive(residentMib: Long?, heapMib: Long, foreground: Boolean, upSeconds: Long) = record(
        "alive",
        "rss" to residentMib?.let { "${it}MiB" },
        "heap" to "${heapMib}MiB",
        "foreground" to foreground,
        "up" to "${upSeconds}s",
    )

    fun SyncDiagnosticLog.checkTimer(state: String, account: Int, detail: Pair<String, Any?>) =
        record("check-timer", "state" to state, "acct" to account, detail)

    fun SyncDiagnosticLog.checkStarted(account: Int) = record("check", "phase" to "start", "acct" to account)

    fun SyncDiagnosticLog.checkFinished(
        account: Int,
        failure: Throwable?,
        cancelled: Boolean,
        millis: Long,
        rssMib: Long?,
    ) = record(
        "check",
        "phase" to "end",
        "acct" to account,
        "outcome" to when {
            cancelled -> "cancelled"
            failure != null -> "failed"
            else -> "ok"
        },
        "error" to failure?.takeUnless { cancelled }?.classChain(),
        "ms" to millis,
        "rss" to rssMib?.let { "${it}MiB" },
    )

    fun SyncDiagnosticLog.checkSkipped(account: Int, reason: String) =
        record("check", "phase" to "skipped", "acct" to account, "reason" to reason)
}

/** Why the JVM is exiting, as far as it can tell: the last of these to be noted before the shutdown hooks run. */
internal enum class ExitCause(val label: String) {
    /** The window was closed (by the user, or Lomiri closing it) and the app left its event loop. */
    WINDOW_CLOSED("window-closed"),
    SIGTERM("sigterm"),
    SIGINT("sigint"),
    SIGHUP("sighup"),

    /** Nothing was noted: main returned or System.exit was called. */
    EXIT("exit"),
}
