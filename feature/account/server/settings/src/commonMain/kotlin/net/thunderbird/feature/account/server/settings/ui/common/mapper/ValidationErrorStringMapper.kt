package net.thunderbird.feature.account.server.settings.ui.common.mapper

import net.thunderbird.core.validation.ValidationError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidateImapPrefix.ValidateImapPrefixError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidatePassword.ValidatePasswordError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidatePort.ValidatePortError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidateServer.ValidateServerError
import net.thunderbird.feature.account.server.settings.domain.usecase.ValidateUsername.ValidateUsernameError
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_imap_prefix_blank
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_password_required
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_port_invalid
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_port_required
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_server_invalid_ip_or_hostname
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_server_required
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_validation_error_username_required
import org.jetbrains.compose.resources.StringResource

fun ValidationError.toResourceString(): StringResource {
    return when (this) {
        is ValidateServerError -> toServerErrorString()
        is ValidatePortError -> toPortErrorString()
        is ValidateUsernameError -> toUsernameErrorString()
        is ValidatePasswordError -> toPasswordErrorString()
        is ValidateImapPrefixError -> toImapPrefixErrorString()
        else -> throw IllegalArgumentException("Unknown error: $this")
    }
}

private fun ValidateServerError.toServerErrorString(): StringResource {
    return when (this) {
        ValidateServerError.EmptyServer -> Res.string.account_server_settings_validation_error_server_required

        ValidateServerError.InvalidHostnameOrIpAddress ->
            Res.string.account_server_settings_validation_error_server_invalid_ip_or_hostname
    }
}

private fun ValidatePortError.toPortErrorString(): StringResource {
    return when (this) {
        is ValidatePortError.EmptyPort -> Res.string.account_server_settings_validation_error_port_required
        is ValidatePortError.InvalidPort -> Res.string.account_server_settings_validation_error_port_invalid
    }
}

private fun ValidateUsernameError.toUsernameErrorString(): StringResource {
    return when (this) {
        ValidateUsernameError.EmptyUsername -> Res.string.account_server_settings_validation_error_username_required
    }
}

private fun ValidatePasswordError.toPasswordErrorString(): StringResource {
    return when (this) {
        ValidatePasswordError.EmptyPassword -> Res.string.account_server_settings_validation_error_password_required
    }
}

private fun ValidateImapPrefixError.toImapPrefixErrorString(): StringResource {
    return when (this) {
        ValidateImapPrefixError.BlankImapPrefix -> Res.string.account_server_settings_validation_error_imap_prefix_blank
    }
}
