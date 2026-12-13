package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedPassword

/**
 * Variant of [TextFieldOutlinedPassword] that only allows the
 * password to be unmasked after the user has authenticated using [Authenticator].
 */
@Suppress("LongParameterList")
@Composable
expect fun ProtectedTextFieldOutlinedPassword(
    value: String,
    onValueChange: (String) -> Unit,
    onWarningChange: (AuthenticationError?) -> Unit,
    authenticator: Authenticator,
    modifier: Modifier = Modifier,
    label: String? = null,
    isEnabled: Boolean = true,
    isReadOnly: Boolean = false,
    isRequired: Boolean = false,
    hasError: Boolean = false,
)
