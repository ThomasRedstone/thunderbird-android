package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Window close waits for registered local draft writes; failed writes leave the editor alive. */
internal class MailWindowLifecycle(private val scope: CoroutineScope) {
    // Registered from the UI thread, read by the shutdown hook's thread too.
    private val participants = ConcurrentHashMap<Any, Pair<suspend () -> Boolean, () -> Unit>>()
    private var closing = false
    private val watchers = CopyOnWriteArrayList<(Boolean) -> Unit>()
    private val transitions = CopyOnWriteArrayList<(Boolean, LifecycleCause) -> Unit>()
    private val resumes = CopyOnWriteArrayList<(ClockGap) -> Unit>()

    /** [watcher] is told true when the window returns to the foreground and false when it leaves it. */
    fun watchForeground(watcher: (Boolean) -> Unit) {
        watchers += watcher
    }

    /** [watcher] is told each change as [watchForeground] is, with the signal that caused it. */
    fun watchTransitions(watcher: (Boolean, LifecycleCause) -> Unit) {
        transitions += watcher
    }

    /** [watcher] is told when the process ran again after it stood still (see [ClockGap]). */
    fun watchResume(watcher: (ClockGap) -> Unit) {
        resumes += watcher
    }

    fun foreground(cause: LifecycleCause = LifecycleCause.FOCUS_GAINED) {
        transitions.forEach { it(true, cause) }
        watchers.forEach { it(true) }
    }

    /** The process stood still for [gap] and runs again; whether it is in the foreground has not changed. */
    fun resumed(gap: ClockGap) {
        resumes.forEach { it(gap) }
    }

    fun register(save: suspend () -> Boolean, background: () -> Unit): AutoCloseable {
        val key = Any()
        participants[key] = save to background
        return AutoCloseable { participants.remove(key) }
    }

    fun requestClose(exit: () -> Unit) {
        if (closing) return
        closing = true
        val saves = participants.values.map { it.first }
        scope.launch {
            try {
                if (saves.all { it() }) exit()
            } finally {
                closing = false
            }
        }
    }

    fun background(cause: LifecycleCause = LifecycleCause.FOCUS_LOST) {
        transitions.forEach { it(false, cause) }
        watchers.forEach { it(false) }
        if (!closing) participants.values.toList().forEach { it.second() }
    }

    /**
     * Saves every open editor on the lifecycle's own (UI) dispatcher, as a window close does, for the shutdown hook.
     * Every editor is tried even after one fails. The result is the number saved and the number registered.
     */
    fun saveAllAsync(): Deferred<Pair<Int, Int>> {
        val saves = participants.values.map { it.first }
        return scope.async {
            @Suppress("TooGenericExceptionCaught") // A failing editor must not stop the others from saving.
            val saved = saves.count {
                try {
                    it()
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    false
                }
            }
            saved to saves.size
        }
    }
}

/** Which signal moved the window into or out of the foreground; [label] is what the diagnostic log records. */
internal enum class LifecycleCause(val label: String) {
    /** AWT's WINDOW_GAINED_FOCUS: the X server gave one of our windows the input focus. */
    FOCUS_GAINED("focus-gained"),

    /** AWT's WINDOW_LOST_FOCUS to no window of ours: Mir's X window manager set the focus to None. */
    FOCUS_LOST("focus-lost"),

    /** The formatted-view helper's window became active. */
    HELPER_ACTIVE("helper-active"),

    /** The formatted-view helper's window stopped being active, and no window of ours has focus. */
    HELPER_INACTIVE("helper-inactive"),

    /** AWT's WINDOW_ICONIFIED: the window manager set WM_STATE to Iconic (Mir does on minimise or hide). */
    ICONIFIED("iconified"),

    /** AWT's WINDOW_DEICONIFIED: WM_STATE is Normal again. */
    DEICONIFIED("deiconified"),
}
