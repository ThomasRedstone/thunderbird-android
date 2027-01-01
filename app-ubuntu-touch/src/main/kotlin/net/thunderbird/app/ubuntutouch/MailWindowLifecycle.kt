package net.thunderbird.app.ubuntutouch

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Window close waits for registered local draft writes; failed writes leave the editor alive.
 *
 * The app is in the foreground while its window is shown (the window's signals, see [AppFocus]) and [screen] is not
 * off: a shown window behind a dark screen is in the background, with [LifecycleCause.SCREEN_OFF], and is back in the
 * foreground with [LifecycleCause.SCREEN_ON]. The screen is read on each window change, at [checkScreen] and, while
 * the window is shown, every [screenPollMillis] (there is no screen signal the app is allowed to receive; see
 * [ScreenState]). All calls come on the UI thread, which [scope] runs on.
 */
internal class MailWindowLifecycle(
    private val scope: CoroutineScope,
    private val screen: ScreenState = ScreenState.Unknown,
    private val screenPollMillis: Long = SCREEN_POLL_MILLIS,
) {
    // Registered from the UI thread, read by the shutdown hook's thread too.
    private val participants = ConcurrentHashMap<Any, Pair<suspend () -> Boolean, () -> Unit>>()
    private var closing = false
    private val watchers = CopyOnWriteArrayList<(Boolean) -> Unit>()
    private val transitions = CopyOnWriteArrayList<(Boolean, LifecycleCause) -> Unit>()
    private val resumes = CopyOnWriteArrayList<(ClockGap) -> Unit>()

    // A freshly started app is shown; the window reports only the changes after that.
    private var windowShown = true
    private var screenOn = true
    private val screenPoll = ScreenPoll(scope, screen, screenPollMillis) { checkScreen() }

    /** Whether the app is in the foreground now: its window shown and the screen not off. */
    val inForeground: Boolean get() = windowShown && screenOn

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
        val wasInForeground = inForeground
        windowShown = true
        screenOn = screen.isOn() != false
        screenPoll.start()
        when {
            screenOn -> announce(true, cause)
            wasInForeground -> announce(false, LifecycleCause.SCREEN_OFF)
        }
    }

    /**
     * Reads the screen now: a shown window goes to the background when it has gone off and back to the foreground
     * when it is lit again. A hidden window changes nothing; its return reads the screen itself. The first call, at
     * start-up, also starts the polling for a shown window.
     */
    fun checkScreen() {
        if (windowShown) screenPoll.start()
        val on = screen.isOn() != false
        if (on == screenOn) return
        screenOn = on
        if (!windowShown) return
        announce(on, if (on) LifecycleCause.SCREEN_ON else LifecycleCause.SCREEN_OFF)
    }

    private fun announce(foreground: Boolean, cause: LifecycleCause) {
        transitions.forEach { it(foreground, cause) }
        watchers.forEach { it(foreground) }
        if (!foreground && !closing) participants.values.toList().forEach { it.second() }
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

    /** The window left; already in the background because the screen is off, nothing more is reported. */
    fun background(cause: LifecycleCause = LifecycleCause.FOCUS_LOST) {
        val wasInForeground = inForeground
        windowShown = false
        screenPoll.stop()
        if (wasInForeground) announce(false, cause)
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

/** Calls [check] every [millis] between [start] and [stop]; never for a screen that cannot be read. */
private class ScreenPoll(
    private val scope: CoroutineScope,
    private val screen: ScreenState,
    private val millis: Long,
    private val check: () -> Unit,
) {
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true || screen === ScreenState.Unknown) return
        job = scope.launch {
            while (isActive) {
                delay(millis)
                check()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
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

    /** The window is shown but the screen went off (see [ScreenState]). */
    SCREEN_OFF("screen-off"),

    /** The screen is lit again with the window shown. */
    SCREEN_ON("screen-on"),
}

/** How often a shown window reads the screen: a glance at the backlight's sysfs files. */
private const val SCREEN_POLL_MILLIS = 5_000L
