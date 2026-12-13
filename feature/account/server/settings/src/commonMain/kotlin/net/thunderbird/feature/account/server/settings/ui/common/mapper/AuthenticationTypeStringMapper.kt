package net.thunderbird.feature.account.server.settings.ui.common.mapper

import app.k9mail.feature.account.common.domain.entity.AuthenticationType
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_authentication_client_certificate
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_authentication_client_oauth
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_authentication_none
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_authentication_password_cleartext
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_authentication_password_encrypted
import org.jetbrains.compose.resources.StringResource

internal fun AuthenticationType.toResourceString(): StringResource {
    return when (this) {
        AuthenticationType.None -> {
            Res.string.account_server_settings_authentication_none
        }

        AuthenticationType.PasswordCleartext -> {
            Res.string.account_server_settings_authentication_password_cleartext
        }

        AuthenticationType.PasswordEncrypted -> {
            Res.string.account_server_settings_authentication_password_encrypted
        }

        AuthenticationType.ClientCertificate -> {
            Res.string.account_server_settings_authentication_client_certificate
        }

        AuthenticationType.OAuth2 -> {
            Res.string.account_server_settings_authentication_client_oauth
        }
    }
}
