package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedPassword

/**
 * Desktop variant: a plain password field. There is no biometric gate, no secure-window flag, and the
 * [authenticator] and [onWarningChange] are not used.
 */
@Suppress("LongParameterList")
@Composable
actual fun ProtectedTextFieldOutlinedPassword(
    value: String,
    onValueChange: (String) -> Unit,
    onWarningChange: (AuthenticationError?) -> Unit,
    authenticator: Authenticator,
    modifier: Modifier,
    label: String?,
    isEnabled: Boolean,
    isReadOnly: Boolean,
    isRequired: Boolean,
    hasError: Boolean,
) {
    var isPasswordVisible by rememberSaveable { mutableStateOf(false) }

    TextFieldOutlinedPassword(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        isEnabled = isEnabled,
        isReadOnly = isReadOnly,
        isRequired = isRequired,
        hasError = hasError,
        isPasswordVisible = isPasswordVisible,
        onPasswordVisibilityToggleClicked = { isPasswordVisible = !isPasswordVisible },
    )
}
