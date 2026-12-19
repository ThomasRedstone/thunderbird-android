package net.thunderbird.app.ubuntutouch

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** An [OnScreenKeyboard] that records what the bridge asks of it and lets a test send edits. */
internal class FakeKeyboard : OnScreenKeyboard {
    val sent = MutableSharedFlow<MaliitTextEdit>(extraBufferCapacity = 16)
    override val events = sent
    override val height: MutableStateFlow<Int> = MutableStateFlow(0)
    override val unavailable: StateFlow<Boolean> = MutableStateFlow(false)

    /** Every call to [focus] as (focused, hiddenText), oldest first. */
    val calls = mutableListOf<Pair<Boolean, Boolean>>()

    val shown: Boolean get() = calls.lastOrNull()?.first == true

    override fun focus(focused: Boolean, hiddenText: Boolean) {
        calls += focused to hiddenText
    }
}
