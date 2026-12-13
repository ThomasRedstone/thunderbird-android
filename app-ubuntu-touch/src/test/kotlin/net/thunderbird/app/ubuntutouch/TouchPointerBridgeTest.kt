package net.thunderbird.app.ubuntutouch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import java.awt.GraphicsEnvironment
import java.awt.Robot
import java.awt.event.InputEvent
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import org.junit.Assume.assumeFalse
import org.junit.Test

/**
 * Drives a real Compose window with AWT mouse input, as Xwayland delivers a finger on the phone.
 * Needs a display (for example `xvfb-run`); skipped when headless.
 */
class TouchPointerBridgeTest {
    @Test(timeout = 60_000)
    fun `a left-button drag scrolls a list and a tap still clicks`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        TouchPointerBridge.install(silentEngineLogger)
        val list = LazyListState()
        val clicks = AtomicInteger()
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                setSize(400, 600)
                setLocation(0, 0)
                setContent {
                    LazyColumn(Modifier.fillMaxSize(), state = list) {
                        items(200) {
                            Box(Modifier.fillMaxWidth().height(60.dp).clickable { clicks.incrementAndGet() })
                        }
                    }
                }
                isVisible = true
            }
        }
        try {
            val robot = x11Robot()
            robot.waitForIdle()
            Thread.sleep(SETTLE_MS)
            val origin = window.contentPane.locationOnScreen
            val x = origin.x + 200

            robot.mouseMove(x, origin.y + 100)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.waitForIdle()
            Thread.sleep(SETTLE_MS)
            assertThat(clicks.get()).isEqualTo(1)

            robot.mouseMove(x, origin.y + 500)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            for (y in 500 downTo 100 step 20) robot.mouseMove(x, origin.y + y)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.waitForIdle()
            Thread.sleep(SETTLE_MS)

            assertThat(list.firstVisibleItemIndex).isGreaterThan(0)
            assertThat(clicks.get()).isEqualTo(1)
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test(timeout = 60_000)
    fun `a held press is a long press and a tap focuses a text field`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        TouchPointerBridge.install(silentEngineLogger)
        val longPresses = AtomicInteger()
        val focused = AtomicBoolean()
        lateinit var window: ComposeWindow
        SwingUtilities.invokeAndWait {
            window = ComposeWindow().apply {
                setSize(400, 600)
                setLocation(0, 0)
                setContent {
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier.fillMaxWidth().height(200.dp)
                                .combinedClickable(onLongClick = { longPresses.incrementAndGet() }, onClick = {}),
                        )
                        BasicTextField(
                            value = "",
                            onValueChange = {},
                            modifier = Modifier.fillMaxWidth().height(200.dp)
                                .onFocusChanged { focused.set(it.isFocused) },
                        )
                    }
                }
                isVisible = true
            }
        }
        try {
            val robot = x11Robot()
            robot.waitForIdle()
            Thread.sleep(SETTLE_MS)
            val origin = window.contentPane.locationOnScreen
            val x = origin.x + 200

            robot.mouseMove(x, origin.y + 100)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            Thread.sleep(LONG_PRESS_MS)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseMove(x, origin.y + 300)
            robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
            robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
            robot.waitForIdle()
            Thread.sleep(SETTLE_MS)

            assertThat(longPresses.get()).isEqualTo(1)
            assertThat(focused.get()).isTrue()
        } finally {
            SwingUtilities.invokeAndWait { window.dispose() }
        }
    }

    private companion object {
        /**
         * The test runs on its own X server. Inherited Wayland session variables make the JDK drive input through the
         * desktop portal's screencast, which waits for a permission prompt on the real desktop and hangs the test.
         */
        fun x11Robot(): Robot {
            System.setProperty("awt.robot.screenshotMethod", "x11")
            return Robot().apply { autoDelay = 10 }
        }

        const val LONG_PRESS_MS = 1_000L
        const val SETTLE_MS = 500L
    }
}
