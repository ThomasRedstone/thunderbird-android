package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScene
import java.awt.AWTEvent
import java.awt.Component
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.lang.reflect.Method
import java.util.WeakHashMap
import net.thunderbird.components.core.logging.Logger

/**
 * Delivers the phone's touchscreen to Compose as touch.
 *
 * Under Ubuntu Touch, Xwayland hands the app a finger as an emulated left mouse button, and Compose for Desktop
 * labels every AWT mouse event [PointerType.Mouse]. Compose's scrollables only drag for non-mouse pointers (mouse
 * users have the wheel), so lists, pagers and scrolling columns could not be dragged with a finger. This queue
 * sends the left button's press, drag and release to the window's Compose scene as [PointerType.Touch] instead,
 * so every scrollable gets drag and fling, and taps and long presses keep working, with no change to any screen.
 * Hover events are dropped, as a touchscreen has no hover.
 *
 * Compose has no public hook for the pointer type of window input, so this reaches the scene through the
 * window's own mouse listener. If that internal shape changes, [install] leaves input as it was and logs once.
 */
@OptIn(InternalComposeUiApi::class)
internal class TouchPointerBridge private constructor(private val access: SceneAccess) : EventQueue() {
    private val mediators = WeakHashMap<Component, Any?>()
    private var touching: Any? = null

    override fun dispatchEvent(event: AWTEvent) {
        if (event is MouseEvent && event !is MouseWheelEvent && handle(event)) return
        super.dispatchEvent(event)
    }

    private fun handle(event: MouseEvent): Boolean {
        val mediator = mediators.getOrPut(event.component) { access.mediatorOf(event.component) }
        val type = mediator?.let { touchTypeOf(event, it) }
        if (mediator != null && type != null) access.sendTouch(mediator, event, type)
        // A finger has no hover, and Compose already saw the press and release as touch.
        return type != null || (mediator != null && event.id in SWALLOWED)
    }

    private fun touchTypeOf(event: MouseEvent, mediator: Any): PointerEventType? {
        val primary = event.button == MouseEvent.BUTTON1
        return when {
            event.id == MouseEvent.MOUSE_PRESSED && primary -> {
                touching = mediator
                PointerEventType.Press
            }

            event.id == MouseEvent.MOUSE_DRAGGED && touching === mediator -> PointerEventType.Move

            event.id == MouseEvent.MOUSE_RELEASED && primary && touching === mediator -> {
                touching = null
                PointerEventType.Release
            }

            else -> null
        }
    }

    /** The internal members of Compose's window input this needs, found once and checked before use. */
    private class SceneAccess(
        private val listenerClass: Class<*>,
        private val listenerOwner: java.lang.reflect.Field,
        private val scene: Method,
        private val position: Method,
        private val process: Method,
    ) {
        fun mediatorOf(component: Component): Any? =
            component.mouseListeners.firstOrNull { listenerClass.isInstance(it) }?.let(listenerOwner::get)

        fun sendTouch(mediator: Any, event: MouseEvent, type: PointerEventType) {
            val scene = scene.invoke(null, mediator) as ComposeScene
            val at = Offset(position.invoke(mediator, event) as Long)
            val send: () -> Unit = {
                scene.sendPointerEvent(
                    eventType = type,
                    position = at,
                    timeMillis = event.`when`,
                    type = PointerType.Touch,
                    nativeEvent = event,
                    button = PointerButton.Primary,
                )
            }
            process.invoke(mediator, send)
        }
    }

    companion object {
        private const val MEDIATOR = "androidx.compose.ui.scene.ComposeSceneMediator"
        private val SWALLOWED = setOf(
            MouseEvent.MOUSE_MOVED,
            MouseEvent.MOUSE_ENTERED,
            MouseEvent.MOUSE_EXITED,
            MouseEvent.MOUSE_CLICKED,
        )

        /** Routes the touchscreen to Compose as touch for every window of the app; call before the first window. */
        fun install(logger: Logger) {
            val access = runCatching {
                val mediator = Class.forName(MEDIATOR)
                val listener = Class.forName("$MEDIATOR\$mouseListener\$1")
                SceneAccess(
                    listenerClass = listener,
                    listenerOwner = listener.getDeclaredField("this$0").apply { isAccessible = true },
                    scene = mediator.getMethod("access\$getScene", mediator),
                    position = mediator.getDeclaredMethod("getPosition-tuRUvjQ", MouseEvent::class.java)
                        .apply { isAccessible = true },
                    process = mediator.getDeclaredMethod("processMouseEvent", Function0::class.java)
                        .apply { isAccessible = true },
                )
            }.getOrElse {
                logger.warn(tag = "TouchPointerBridge", throwable = it) {
                    "Touch input stays mouse input: Compose window input changed"
                }
                return
            }
            Toolkit.getDefaultToolkit().systemEventQueue.push(TouchPointerBridge(access))
        }
    }
}
