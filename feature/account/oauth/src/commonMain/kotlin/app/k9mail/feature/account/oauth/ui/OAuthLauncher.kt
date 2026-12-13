package app.k9mail.feature.account.oauth.ui

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent

/**
 * Remembers a function that launches the given [OAuthIntent] and reports the outcome as
 * (result code, result data) to [onResult].
 *
 * Android: the original `rememberLauncherForActivityResult(StartActivityForResult())` code.
 * Desktop: OAuth is not supported, so launching does nothing.
 */
@Composable
internal expect fun rememberOAuthLauncher(
    onResult: (resultCode: Int, data: OAuthIntent?) -> Unit,
): (OAuthIntent) -> Unit
