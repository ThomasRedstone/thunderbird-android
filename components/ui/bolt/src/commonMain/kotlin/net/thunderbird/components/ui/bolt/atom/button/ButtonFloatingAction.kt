package net.thunderbird.components.ui.bolt.atom.button

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import net.thunderbird.components.ui.bolt.PreviewWithThemes
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import androidx.compose.material3.FloatingActionButton as Material3FloatingActionButton
import androidx.compose.material3.Icon as Material3Icon

/**
 * The screen's primary action as a 56 dp floating button in the primary container colour, such as the message list's
 * compose button.
 */
@Composable
fun ButtonFloatingAction(
    onClick: () -> Unit,
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Material3FloatingActionButton(
        onClick = onClick,
        modifier = modifier,
    ) {
        Material3Icon(
            modifier = Modifier.size(BoltTheme.sizes.icon),
            imageVector = imageVector,
            contentDescription = contentDescription,
        )
    }
}

@Composable
@Preview(showBackground = true)
internal fun ButtonFloatingActionPreview() {
    PreviewWithThemes {
        ButtonFloatingAction(
            onClick = { },
            imageVector = Icons.Outlined.Edit,
            contentDescription = null,
        )
    }
}
