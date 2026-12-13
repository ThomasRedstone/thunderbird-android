package net.thunderbird.feature.account.server.settings.ui.common.mapper

import app.k9mail.feature.account.common.domain.entity.ConnectionSecurity
import net.thunderbird.feature.account.server.settings.resources.Res
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_connection_security_none
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_connection_security_ssl
import net.thunderbird.feature.account.server.settings.resources.account_server_settings_connection_security_start_tls
import org.jetbrains.compose.resources.StringResource

internal fun ConnectionSecurity.toResourceString(): StringResource {
    return when (this) {
        ConnectionSecurity.None -> Res.string.account_server_settings_connection_security_none
        ConnectionSecurity.StartTLS -> Res.string.account_server_settings_connection_security_start_tls
        ConnectionSecurity.TLS -> Res.string.account_server_settings_connection_security_ssl
    }
}
