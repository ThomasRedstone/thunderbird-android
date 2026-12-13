package app.k9mail.feature.account.oauth.ui

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent

@Composable
@Suppress("UNUSED_PARAMETER")
internal actual fun rememberOAuthLauncher(
    onResult: (resultCode: Int, data: OAuthIntent?) -> Unit,
): (OAuthIntent) -> Unit = { /* OAuth is not supported on desktop JVM; no intent is ever produced. */ }
