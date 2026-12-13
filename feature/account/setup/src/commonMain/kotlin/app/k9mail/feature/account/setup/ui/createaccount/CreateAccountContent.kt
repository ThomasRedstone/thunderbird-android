package app.k9mail.feature.account.setup.ui.createaccount

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_create_account_created
import app.k9mail.feature.account.setup.resources.account_setup_create_account_creating
import app.k9mail.feature.account.setup.resources.account_setup_create_account_error
import net.thunderbird.components.ui.bolt.molecule.ContentLoadingErrorView
import net.thunderbird.components.ui.bolt.molecule.ErrorView
import net.thunderbird.components.ui.bolt.molecule.LoadingView
import net.thunderbird.components.ui.bolt.template.ResponsiveWidthContainer
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun CreateAccountContent(
    state: CreateAccountContract.State,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    ResponsiveWidthContainer(
        modifier = Modifier
            .padding(contentPadding)
            .testTag("CreateAccountContent")
            .then(modifier),
    ) { contentPadding ->
        ContentLoadingErrorView(
            state = state,
            loading = {
                LoadingView(
                    message = stringResource(Res.string.account_setup_create_account_creating),
                )
            },
            error = {
                ErrorView(
                    title = stringResource(Res.string.account_setup_create_account_error),
                )
            },
            content = {
                LoadingView(
                    message = stringResource(Res.string.account_setup_create_account_created),
                )
            },
            modifier = Modifier.fillMaxSize().padding(contentPadding),
        )
    }
}
