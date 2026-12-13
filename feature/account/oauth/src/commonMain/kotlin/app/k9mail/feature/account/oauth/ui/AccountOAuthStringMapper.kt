package app.k9mail.feature.account.oauth.ui

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.oauth.resources.Res
import app.k9mail.feature.account.oauth.resources.account_oauth_error_browser_not_available
import app.k9mail.feature.account.oauth.resources.account_oauth_error_canceled
import app.k9mail.feature.account.oauth.resources.account_oauth_error_failed
import app.k9mail.feature.account.oauth.resources.account_oauth_error_not_supported
import app.k9mail.feature.account.oauth.ui.AccountOAuthContract.Error
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Error.toResourceString(): String {
    return when (this) {
        Error.BrowserNotAvailable -> stringResource(Res.string.account_oauth_error_browser_not_available)
        Error.Canceled -> stringResource(Res.string.account_oauth_error_canceled)
        Error.NotSupported -> stringResource(Res.string.account_oauth_error_not_supported)
        is Error.Unknown -> stringResource(Res.string.account_oauth_error_failed, error.message.toString())
    }
}
