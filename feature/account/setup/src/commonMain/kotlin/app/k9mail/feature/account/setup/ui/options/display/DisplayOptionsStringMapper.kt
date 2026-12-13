package app.k9mail.feature.account.setup.ui.options.display

import app.k9mail.feature.account.setup.domain.usecase.ValidateAccountName.ValidateAccountNameError
import app.k9mail.feature.account.setup.domain.usecase.ValidateAccountName.ValidateAccountNameError.BlankAccountName
import app.k9mail.feature.account.setup.domain.usecase.ValidateDisplayName.ValidateDisplayNameError
import app.k9mail.feature.account.setup.domain.usecase.ValidateDisplayName.ValidateDisplayNameError.EmptyDisplayName
import app.k9mail.feature.account.setup.domain.usecase.ValidateEmailSignature.ValidateEmailSignatureError
import app.k9mail.feature.account.setup.domain.usecase.ValidateEmailSignature.ValidateEmailSignatureError.BlankEmailSignature
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_options_account_name_error_blank
import app.k9mail.feature.account.setup.resources.account_setup_options_email_signature_error_blank
import app.k9mail.feature.account.setup.resources.account_setup_options_your_name_error_required
import net.thunderbird.core.validation.ValidationError
import org.jetbrains.compose.resources.StringResource

internal fun ValidationError.toResourceString(): StringResource {
    return when (this) {
        is ValidateAccountNameError -> toAccountNameErrorString()
        is ValidateDisplayNameError -> toDisplayNameErrorString()
        is ValidateEmailSignatureError -> toEmailSignatureErrorString()
        else -> throw IllegalArgumentException("Unknown error: $this")
    }
}

private fun ValidateAccountNameError.toAccountNameErrorString(): StringResource {
    return when (this) {
        is BlankAccountName -> Res.string.account_setup_options_account_name_error_blank
    }
}

private fun ValidateDisplayNameError.toDisplayNameErrorString(): StringResource {
    return when (this) {
        is EmptyDisplayName -> Res.string.account_setup_options_your_name_error_required
    }
}

private fun ValidateEmailSignatureError.toEmailSignatureErrorString(): StringResource {
    return when (this) {
        is BlankEmailSignature -> Res.string.account_setup_options_email_signature_error_blank
    }
}
