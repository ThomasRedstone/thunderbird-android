@file:OptIn(ExperimentalComposeUiApi::class)

package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.text.input.BackspaceCommand
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.SetComposingTextCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How long the keyboard stays up after the last text field released it. Moving focus from one field to the next
 * ends the first field's input session just before the second one starts; this keeps that from hiding and
 * re-showing the keyboard.
 */
internal const val KEYBOARD_HIDE_GRACE_MILLIS = 80L

/** How long after an edit the probe reads the field, so the edit has reached the field's state. */
private const val PROBE_SETTLE_MILLIS = 150L

/** The keyboard behind [KeyboardBridge], for a screen that reports on it; `null` without one. */
@Suppress("CompositionLocalAllowlist") // Lets a screen report keyboard trouble without a parameter on every screen.
internal val LocalOnScreenKeyboard = staticCompositionLocalOf<OnScreenKeyboard?> { null }

/**
 * Gives every text field below it the on-screen [keyboard]. A field that takes focus starts an input session; this
 * shows the keyboard for it and applies what the keyboard sends to that field only, through the field's own edit
 * handling, so a screen needs no keyboard code of its own. The session still goes on to the platform, so a
 * hardware keyboard keeps working. The content is also kept clear of the keyboard while it is up.
 */
@Suppress("ContentSlotReused") // Only one branch runs for the life of the app: the keyboard never appears or goes.
@Composable
internal fun KeyboardBridge(
    keyboard: OnScreenKeyboard?,
    probe: KeyboardProbe? = null,
    content: @Composable () -> Unit,
) {
    if (keyboard == null) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val interceptor = remember(keyboard, scope, probe) {
        KeyboardInterceptor(keyboard, scope, KEYBOARD_HIDE_GRACE_MILLIS, probe)
    }
    interceptor.focusManager = focusManager
    DisposableEffect(interceptor) { onDispose { interceptor.release() } }
    val height by keyboard.height.collectAsState()
    val windowHeight = LocalWindowInfo.current.containerSize.height.coerceAtLeast(0)
    val inset = with(LocalDensity.current) { height.coerceIn(0, windowHeight).toDp() }
    CompositionLocalProvider(LocalOnScreenKeyboard provides keyboard) {
        InterceptPlatformTextInput(interceptor) {
            Box(Modifier.fillMaxSize().padding(bottom = inset)) { content() }
        }
    }
}

internal class KeyboardInterceptor(
    private val keyboard: OnScreenKeyboard,
    private val scope: CoroutineScope,
    private val hideGraceMillis: Long,
    private val probe: KeyboardProbe? = null,
) : PlatformTextInputInterceptor {
    var focusManager: FocusManager? = null
    private var sessions = 0
    private var current: PlatformTextInputMethodRequest? = null
    private var pendingHide: Job? = null

    // The keyboard's edits are a single-reader stream: one reader for the life of the app, applying each edit to
    // whichever field holds the session now, so an edit typed while focus moves between fields is never lost.
    private val reader: Job = scope.launch {
        keyboard.events.collect { edit -> current?.let { apply(it, edit) } }
    }

    override suspend fun interceptStartInputMethod(
        request: PlatformTextInputMethodRequest,
        nextHandler: PlatformTextInputSession,
    ): Nothing {
        sessions++
        current = request
        probe?.report("start", request)
        pendingHide?.cancel()
        pendingHide = null
        val type = request.imeOptions.keyboardType
        keyboard.focus(true, hiddenText = type == KeyboardType.Password || type == KeyboardType.NumberPassword)
        try {
            nextHandler.startInputMethod(request)
        } finally {
            sessions--
            probe?.report("end", request)
            if (current === request) current = null
            if (sessions == 0) hideLater()
        }
    }

    /** The app is going away: hide the keyboard now. */
    fun release() {
        reader.cancel()
        pendingHide?.cancel()
        pendingHide = null
        keyboard.focus(false)
    }

    private fun hideLater() {
        pendingHide?.cancel()
        pendingHide = scope.launch {
            delay(hideGraceMillis)
            if (sessions == 0) keyboard.focus(false)
        }
    }

    private fun apply(request: PlatformTextInputMethodRequest, edit: MaliitTextEdit) {
        val commands: List<EditCommand> = when (edit) {
            is MaliitTextEdit.Commit -> listOf(CommitTextCommand(edit.text, 1))

            is MaliitTextEdit.Preedit -> listOf(SetComposingTextCommand(edit.text, 1))

            MaliitTextEdit.Backspace -> listOf(BackspaceCommand())

            MaliitTextEdit.Enter -> {
                if (request.imeOptions.singleLine) {
                    enter(request)
                    return
                }
                listOf(CommitTextCommand("\n", 1))
            }
        }
        request.onEditCommand(commands)
        probe?.let {
            scope.launch {
                delay(PROBE_SETTLE_MILLIS)
                it.report("edit", request)
            }
        }
    }

    /** Enter in a one-line field is its IME action; unless that moves on to another field, it ends the editing. */
    private fun enter(request: PlatformTextInputMethodRequest) {
        val action = request.imeOptions.imeAction.takeIf { it != ImeAction.Default } ?: ImeAction.Done
        request.onImeAction?.invoke(action)
        if (action != ImeAction.Next) focusManager?.clearFocus()
    }
}
