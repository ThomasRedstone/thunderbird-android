package app.k9mail.feature.account.oauth.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent
import app.k9mail.feature.account.oauth.domain.entity.OAuthSignInOutcome
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

// Same values as android.app.Activity.RESULT_OK / RESULT_CANCELED.
private const val RESULT_OK = -1
private const val RESULT_CANCELED = 0

/**
 * Runs the host-bound sign-in carried by the intent. Leaving the screen cancels the coroutine, which abandons the
 * host's attempt; a cancelled sign-in reports nothing.
 */
@Composable
internal actual fun rememberOAuthLauncher(
    onResult: (resultCode: Int, data: OAuthIntent?) -> Unit,
): (OAuthIntent) -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnResult = rememberUpdatedState(onResult)
    return remember(scope) {
        { intent ->
            scope.launch {
                val outcome = try {
                    intent.signIn()
                } catch (e: CancellationException) {
                    throw e
                } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                    OAuthSignInOutcome.Failed(e)
                }
                if (outcome == OAuthSignInOutcome.Canceled) {
                    currentOnResult.value(RESULT_CANCELED, null)
                } else {
                    currentOnResult.value(RESULT_OK, intent.withOutcome(outcome))
                }
            }
        }
    }
}
