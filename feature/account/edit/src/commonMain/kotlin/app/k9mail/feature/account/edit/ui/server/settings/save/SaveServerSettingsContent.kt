package app.k9mail.feature.account.edit.ui.server.settings.save

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.k9mail.feature.account.edit.resources.Res
import app.k9mail.feature.account.edit.resources.account_edit_save_server_settings_error_message
import app.k9mail.feature.account.edit.resources.account_edit_save_server_settings_loading_message
import app.k9mail.feature.account.edit.resources.account_edit_save_server_settings_success_message
import net.thunderbird.components.ui.bolt.molecule.ContentLoadingErrorView
import net.thunderbird.components.ui.bolt.molecule.ErrorView
import net.thunderbird.components.ui.bolt.molecule.LoadingView
import net.thunderbird.components.ui.bolt.template.ResponsiveWidthContainer
import org.jetbrains.compose.resources.stringResource

@Composable
fun SaveServerSettingsContent(
    state: SaveServerSettingsContract.State,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    ResponsiveWidthContainer(
        modifier = Modifier
            .testTag("SaveServerSettingsContent")
            .padding(contentPadding)
            .then(modifier),
    ) { contentPadding ->
        ContentLoadingErrorView(
            state = state,
            loading = {
                LoadingView(
                    message = stringResource(Res.string.account_edit_save_server_settings_loading_message),
                )
            },
            error = {
                ErrorView(
                    title = stringResource(Res.string.account_edit_save_server_settings_error_message),
                )
            },
            content = {
                LoadingView(
                    message = stringResource(Res.string.account_edit_save_server_settings_success_message),
                )
            },
            modifier = Modifier.fillMaxSize().padding(contentPadding),
        )
    }
}
