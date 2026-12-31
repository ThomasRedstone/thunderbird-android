package net.thunderbird.components.ui.bolt.organism.drawer

import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material3.ModalNavigationDrawer as Material3ModalNavigationDrawer

@Composable
fun ModalNavigationDrawer(
    drawerContent: @Composable (closeDrawer: () -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    content: @Composable (openDrawer: () -> Unit) -> Unit,
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
    val closeDrawer: () -> Unit = {
        scope.launch {
            delay(DRAWER_CLOSE_DELAY)
            drawerState.close()
        }
    }

    Material3ModalNavigationDrawer(
        drawerContent = { drawerContent(closeDrawer) },
        // Escape closes an open drawer before anything in the content sees it, as back does on Android.
        modifier = modifier.onPreviewKeyEvent { event ->
            val closes = event.key == Key.Escape && drawerState.isOpen
            if (closes && event.type == KeyEventType.KeyUp) scope.launch { drawerState.close() }
            closes
        },
        drawerState = drawerState,
        gesturesEnabled = gesturesEnabled,
        content = { content(openDrawer) },
    )
}

/**
 * Delay before closing the drawer to avoid the drawer being closed immediately and give time
 * for the ripple effect to finish.
 */
private const val DRAWER_CLOSE_DELAY = 250L
