package app.k9mail.feature.account.setup.ui.options.display

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.k9mail.feature.account.common.ui.AppTitleTopHeader
import app.k9mail.feature.account.common.ui.item.defaultHeadlineItemPadding
import app.k9mail.feature.account.common.ui.item.defaultItemPadding
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_options_account_name_label
import app.k9mail.feature.account.setup.resources.account_setup_options_email_signature_label
import app.k9mail.feature.account.setup.resources.account_setup_options_section_display_options
import app.k9mail.feature.account.setup.resources.account_setup_options_your_name_label
import app.k9mail.feature.account.setup.ui.options.display.DisplayOptionsContract.Event
import app.k9mail.feature.account.setup.ui.options.display.DisplayOptionsContract.State
import net.thunderbird.components.ui.bolt.atom.text.TextLabelSmall
import net.thunderbird.components.ui.bolt.molecule.input.TextInput
import net.thunderbird.components.ui.bolt.template.ResponsiveWidthContainer
import net.thunderbird.components.ui.bolt.theme.BoltTheme
import org.jetbrains.compose.resources.stringResource

@Suppress("LongMethod")
@Composable
internal fun DisplayOptionsContent(
    state: State,
    onEvent: (Event) -> Unit,
    contentPadding: PaddingValues,
    brandName: String,
    modifier: Modifier = Modifier,
) {
    ResponsiveWidthContainer(
        modifier = modifier
            .fillMaxSize()
            .testTag("DisplayOptionsContent")
            .padding(contentPadding)
            .consumeWindowInsets(contentPadding)
            .imePadding(),
    ) { responsiveWidthPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = responsiveWidthPadding,
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(BoltTheme.spacings.default),
        ) {
            item {
                AppTitleTopHeader(
                    title = brandName,
                )
            }

            item {
                TextLabelSmall(
                    text = stringResource(Res.string.account_setup_options_section_display_options),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(defaultHeadlineItemPadding()),
                )
            }

            item {
                TextInput(
                    text = state.accountName.value,
                    errorMessage = state.accountName.error?.toResourceString()?.let { stringResource(it) },
                    onTextChange = { onEvent(Event.OnAccountNameChanged(it)) },
                    label = stringResource(Res.string.account_setup_options_account_name_label),
                    contentPadding = defaultItemPadding(),
                    modifier = Modifier.testTag("account_setup_display_options_account_name_input"),
                )
            }

            item {
                TextInput(
                    text = state.displayName.value,
                    errorMessage = state.displayName.error?.toResourceString()?.let { stringResource(it) },
                    onTextChange = { onEvent(Event.OnDisplayNameChanged(it)) },
                    label = stringResource(Res.string.account_setup_options_your_name_label),
                    contentPadding = defaultItemPadding(),
                    isRequired = true,
                    modifier = Modifier.testTag("account_setup_display_options_display_name_input"),
                )
            }

            item {
                TextInput(
                    text = state.emailSignature.value,
                    errorMessage = state.emailSignature.error?.toResourceString()?.let { stringResource(it) },
                    onTextChange = { onEvent(Event.OnEmailSignatureChanged(it)) },
                    label = stringResource(Res.string.account_setup_options_email_signature_label),
                    contentPadding = defaultItemPadding(),
                    isSingleLine = false,
                    modifier = Modifier.testTag("account_setup_display_options_signature_input"),
                )
            }

            item {
                Spacer(modifier = Modifier.requiredHeight(BoltTheme.sizes.smaller))
            }
        }
    }
}
