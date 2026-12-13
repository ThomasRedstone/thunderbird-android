package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import net.thunderbird.components.core.outcome.Outcome

/**
 * Desktop has no biometric prompt, so authentication always fails with [AuthenticationError.UnableToStart].
 */
@Composable
actual fun rememberBiometricAuthenticator(
    title: String,
    subtitle: String,
): Authenticator = remember {
    Authenticator { Outcome.Failure(AuthenticationError.UnableToStart) }
}
