package app.k9mail.feature.account.setup.ui.autodiscovery

import app.k9mail.feature.account.setup.domain.entity.AutoDiscoveryConnectionSecurity
import app.k9mail.feature.account.setup.domain.usecase.ValidateConfigurationApproval
import app.k9mail.feature.account.setup.domain.usecase.ValidateEmailAddress
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_connection_security_ssl
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_connection_security_start_tls
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_approval_error_approval_required
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_validation_error_email_address_invalid
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_validation_error_email_address_not_allowed
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_validation_error_email_address_not_supported
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_validation_error_email_address_required
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_validation_error_password_required
import app.k9mail.feature.account.setup.resources.account_setup_error_network
import app.k9mail.feature.account.setup.resources.account_setup_error_unknown
import net.thunderbird.core.validation.ValidationError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidatePassword
import org.jetbrains.compose.resources.StringResource

internal fun AutoDiscoveryConnectionSecurity.toAutoDiscoveryConnectionSecurityString(): StringResource {
    return when (this) {
        AutoDiscoveryConnectionSecurity.StartTLS -> {
            Res.string.account_setup_auto_discovery_connection_security_start_tls
        }

        AutoDiscoveryConnectionSecurity.TLS -> Res.string.account_setup_auto_discovery_connection_security_ssl
    }
}

internal fun AccountAutoDiscoveryContract.Error.toAutoDiscoveryErrorString(): StringResource {
    return when (this) {
        AccountAutoDiscoveryContract.Error.NetworkError -> Res.string.account_setup_error_network
        AccountAutoDiscoveryContract.Error.UnknownError -> Res.string.account_setup_error_unknown
    }
}

internal fun ValidationError.toAutoDiscoveryValidationErrorString(): StringResource {
    return when (this) {
        is ValidateEmailAddress.ValidateEmailAddressError -> toEmailAddressErrorString()
        is ValidatePassword.ValidatePasswordError -> toPasswordErrorString()
        is ValidateConfigurationApproval.ValidateConfigurationApprovalError -> toConfigurationApprovalErrorString()
        else -> throw IllegalArgumentException("Unknown error: $this")
    }
}

private fun ValidateEmailAddress.ValidateEmailAddressError.toEmailAddressErrorString(): StringResource {
    return when (this) {
        ValidateEmailAddress.ValidateEmailAddressError.EmptyEmailAddress -> {
            Res.string.account_setup_auto_discovery_validation_error_email_address_required
        }

        ValidateEmailAddress.ValidateEmailAddressError.NotAllowed -> {
            Res.string.account_setup_auto_discovery_validation_error_email_address_not_allowed
        }

        ValidateEmailAddress.ValidateEmailAddressError.InvalidOrNotSupported -> {
            Res.string.account_setup_auto_discovery_validation_error_email_address_not_supported
        }

        ValidateEmailAddress.ValidateEmailAddressError.InvalidEmailAddress -> {
            Res.string.account_setup_auto_discovery_validation_error_email_address_invalid
        }
    }
}

private fun ValidatePassword.ValidatePasswordError.toPasswordErrorString(): StringResource {
    return when (this) {
        ValidatePassword.ValidatePasswordError.EmptyPassword -> {
            Res.string.account_setup_auto_discovery_validation_error_password_required
        }
    }
}

private fun ValidateConfigurationApproval.ValidateConfigurationApprovalError.toConfigurationApprovalErrorString():
    StringResource {
    return when (this) {
        ValidateConfigurationApproval.ValidateConfigurationApprovalError.ApprovalRequired -> {
            Res.string.account_setup_auto_discovery_result_approval_error_approval_required
        }
    }
}
