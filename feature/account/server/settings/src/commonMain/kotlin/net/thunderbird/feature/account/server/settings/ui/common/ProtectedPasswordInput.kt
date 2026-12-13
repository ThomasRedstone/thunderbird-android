package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import net.thunderbird.components.ui.bolt.molecule.input.InputLayout
import net.thunderbird.components.ui.bolt.molecule.input.inputContentPadding
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_authentication_failed
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_authentication_screen_lock_required
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_authentication_subtitle
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_authentication_title
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_authentication_unable_to_start
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_password_input_label
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val SHOW_WARNING_DURATION = 5000L

/**
 * Variant of [PasswordInput] that only allows the password to be unmasked after the user has authenticated using
 * [Authenticator] that defaults to [rememberBiometricAuthenticator].
 */
@Composable
fun ProtectedPasswordInput(
    onPasswordChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: String = "",
    isRequired: Boolean = false,
    errorMessage: String? = null,
    contentPadding: PaddingValues = inputContentPadding(),
    authenticator: Authenticator = rememberBiometricAuthenticator(
        title = stringResource(Res.string.account_server_settings_password_authentication_title),
        subtitle = stringResource(Res.string.account_server_settings_password_authentication_subtitle),
    ),
) {
    var authenticationError by remember { mutableStateOf<AuthenticationError?>(value = null) }
    val authenticationWarning = authenticationError?.let { stringResource(it.mapToStringRes()) }

    LaunchedEffect(key1 = authenticationError) {
        if (authenticationError != null) {
            delay(SHOW_WARNING_DURATION)
            authenticationError = null
        }
    }

    InputLayout(
        modifier = modifier,
        contentPadding = contentPadding,
        errorMessage = errorMessage,
        warningMessage = authenticationWarning,
    ) {
        ProtectedTextFieldOutlinedPassword(
            value = password,
            onValueChange = onPasswordChange,
            onWarningChange = { authenticationError = it },
            authenticator = authenticator,
            label = stringResource(Res.string.account_server_settings_password_input_label),
            isRequired = isRequired,
            hasError = errorMessage != null,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun AuthenticationError.mapToStringRes(): StringResource {
    return when (this) {
        AuthenticationError.NotAvailable ->
            Res.string.account_server_settings_password_authentication_screen_lock_required

        AuthenticationError.Failed ->
            Res.string.account_server_settings_password_authentication_failed

        AuthenticationError.UnableToStart ->
            Res.string.account_server_settings_password_authentication_unable_to_start
    }
}
