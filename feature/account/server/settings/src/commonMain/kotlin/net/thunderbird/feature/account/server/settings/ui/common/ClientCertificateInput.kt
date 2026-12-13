package net.thunderbird.feature.account.server.settings.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import net.thunderbird.components.ui.bolt.molecule.input.inputContentPadding

/**
 * Input for choosing a client certificate alias.
 *
 * Android uses the system `KeyChain`; platforms without one show a disabled input.
 */
@Composable
expect fun ClientCertificateInput(
    alias: String?,
    onValueChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    contentPadding: PaddingValues = inputContentPadding(),
)
