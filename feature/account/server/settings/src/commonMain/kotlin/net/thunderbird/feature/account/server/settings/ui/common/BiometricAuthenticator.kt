package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.runtime.Composable

/**
 * Creates and remembers the platform [Authenticator] used to protect unmasking a password.
 *
 * Android uses `BiometricPrompt`; platforms without one return an [Authenticator] that always fails with
 * [AuthenticationError.UnableToStart].
 *
 * @param title The title to display on the authentication prompt.
 * @param subtitle The subtitle to display on the authentication prompt.
 */
@Composable
expect fun rememberBiometricAuthenticator(
    title: String,
    subtitle: String,
): Authenticator
