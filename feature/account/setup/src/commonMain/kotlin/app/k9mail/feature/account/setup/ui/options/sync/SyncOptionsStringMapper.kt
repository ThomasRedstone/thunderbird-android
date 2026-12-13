package app.k9mail.feature.account.setup.ui.options.sync

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.setup.domain.entity.EmailCheckFrequency
import app.k9mail.feature.account.setup.domain.entity.EmailDisplayCount
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_options_email_check_frequency_hours
import app.k9mail.feature.account.setup.resources.account_setup_options_email_check_frequency_minutes
import app.k9mail.feature.account.setup.resources.account_setup_options_email_check_frequency_never
import app.k9mail.feature.account.setup.resources.account_setup_options_email_display_count_messages
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmailDisplayCount.toResourceString(): String = pluralStringResource(
    Res.plurals.account_setup_options_email_display_count_messages,
    count,
    count,
)

@Suppress("MagicNumber")
@Composable
internal fun EmailCheckFrequency.toResourceString(): String {
    return when (minutes) {
        -1 -> stringResource(Res.string.account_setup_options_email_check_frequency_never)

        in 1..59 -> pluralStringResource(
            Res.plurals.account_setup_options_email_check_frequency_minutes,
            minutes,
            minutes,
        )

        else -> pluralStringResource(
            Res.plurals.account_setup_options_email_check_frequency_hours,
            (minutes / 60),
            (minutes / 60),
        )
    }
}
