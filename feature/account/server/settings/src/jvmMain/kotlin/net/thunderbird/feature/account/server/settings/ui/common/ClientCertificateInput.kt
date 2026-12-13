package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedFakeSelect
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_client_certificate_none_selected
import org.jetbrains.compose.resources.stringResource

/**
 * Desktop has no system key chain to choose a client certificate from, so the input is shown but does nothing.
 */
@Composable
actual fun ClientCertificateInput(
    alias: String?,
    onValueChange: (String?) -> Unit,
    modifier: Modifier,
    label: String?,
    contentPadding: PaddingValues,
) {
    Column(
        modifier = Modifier
            .padding(contentPadding)
            .fillMaxWidth()
            .then(modifier),
    ) {
        TextFieldOutlinedFakeSelect(
            text = alias ?: stringResource(Res.string.account_server_settings_client_certificate_none_selected),
            onClick = {},
            modifier = Modifier.fillMaxWidth(),
            label = label,
        )
    }
}
