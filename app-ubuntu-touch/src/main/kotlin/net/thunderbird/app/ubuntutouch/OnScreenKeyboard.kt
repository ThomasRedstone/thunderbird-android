package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** What [KeyboardBridge] needs from the phone's on-screen keyboard; [MaliitKeyboard] is the real one. */
internal interface OnScreenKeyboard {
    /** Edits the keyboard sends for the focused field. */
    val events: Flow<MaliitTextEdit>

    /** Pixels of the window the keyboard covers; 0 while it is hidden. */
    val height: StateFlow<Int>

    /** True while the keyboard could not be reached. */
    val unavailable: StateFlow<Boolean>

    /** Shows the keyboard for a text field ([hiddenText] for passwords) or hides it. */
    fun focus(focused: Boolean, hiddenText: Boolean = false)
}
