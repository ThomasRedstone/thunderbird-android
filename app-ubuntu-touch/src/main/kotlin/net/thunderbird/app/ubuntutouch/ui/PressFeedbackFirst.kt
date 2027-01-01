package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * The page to show for [target], the page the user asked for: the same, but a change reaches it only after the tap's
 * pressed state (the ripple of the row or button) has been drawn for [PRESS_FEEDBACK_NANOS] of frames.
 *
 * Otherwise the click and the new page land in one frame. A page opened for the first time composes its classes as it
 * loads them from the app's jars, and with the jars out of the page cache and the disk busy that frame takes seconds:
 * nothing on screen changed, and the tap looked ignored. Drawing the pressed state first shows the tap was taken.
 */
@Composable
internal fun <T> shownAfterPressFeedback(target: T): T {
    var shown by remember { mutableStateOf(target) }
    if (shown != target) {
        LaunchedEffect(target) {
            // The effect starts in the frame that draws the press; the first frame awaited here comes after it.
            val first = withFrameNanos { it }
            while (withFrameNanos { it } - first < PRESS_FEEDBACK_NANOS) Unit
            shown = target
        }
    }
    return shown
}

/**
 * Long enough for Material's pressed state layer (15 ms) and most of its ripple fade-in (75 ms): about three frames at
 * 60 Hz after the first one that draws the press.
 */
internal const val PRESS_FEEDBACK_NANOS = 48_000_000L
