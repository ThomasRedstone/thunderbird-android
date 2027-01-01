package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class PressFeedbackFirstTest {
    @Test
    fun `a tapped page composes only after the press has had frames of its own`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent {
            var page by remember { mutableStateOf("list") }
            when (shownAfterPressFeedback(page)) {
                "list" -> BasicText("Open settings", Modifier.clickable { page = "settings" })
                else -> BasicText("Settings page")
            }
        }
        onNodeWithText("Open settings").performClick()

        // The frame the click lands in, and the few after it, still show the pressed control.
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNodeWithText("Open settings").assertExists()
        onNodeWithText("Settings page").assertDoesNotExist()

        mainClock.advanceTimeBy(PRESS_FEEDBACK_NANOS / 1_000_000 + FRAME_MILLIS * 2)
        onNodeWithText("Settings page").assertExists()
        onNodeWithText("Open settings").assertDoesNotExist()
    }

    @Test
    fun `the first page shows at once`() = runComposeUiTest {
        mainClock.autoAdvance = false
        setContent { BasicText(shownAfterPressFeedback("first")) }
        mainClock.advanceTimeByFrame()

        onNodeWithText("first").assertExists()
    }

    private companion object {
        const val FRAME_MILLIS = 16L
    }
}
