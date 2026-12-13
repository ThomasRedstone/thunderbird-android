package app.k9mail.feature.account.oauth.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import app.k9mail.feature.account.oauth.domain.entity.OAuthIntent

@Composable
internal actual fun rememberOAuthLauncher(
    onResult: (resultCode: Int, data: OAuthIntent?) -> Unit,
): (OAuthIntent) -> Unit {
    val oAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        onResult(it.resultCode, it.data)
    }
    return { intent -> oAuthLauncher.launch(intent) }
}
