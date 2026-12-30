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

    /** [watcher] is told true when the window returns to the foreground and false when it leaves it. */
    fun watchForeground(watcher: (Boolean) -> Unit) {
        watchers += watcher
    }

    fun foreground() {
        watchers.forEach { it(true) }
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

    fun background() {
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
