package app.k9mail.feature.account.setup.ui.autodiscovery.view

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_approval_checkbox_label
import app.k9mail.feature.account.setup.ui.autodiscovery.toAutoDiscoveryValidationErrorString
import net.thunderbird.components.ui.bolt.molecule.input.CheckboxInput
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import net.thunderbird.core.validation.input.BooleanInputField
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AutoDiscoveryResultApprovalView(
    approvalState: BooleanInputField,
    onApprovalChange: (Boolean) -> Unit,
) {
    Spacer(modifier = Modifier.height(BoltTheme.spacings.default))

    CheckboxInput(
        text = stringResource(
            Res.string.account_setup_auto_discovery_result_approval_checkbox_label,
        ),
        checked = approvalState.value ?: false,
        onCheckedChange = onApprovalChange,
        errorMessage = approvalState.error?.toAutoDiscoveryValidationErrorString()?.let { stringResource(it) },
        contentPadding = PaddingValues(),
    )
}
