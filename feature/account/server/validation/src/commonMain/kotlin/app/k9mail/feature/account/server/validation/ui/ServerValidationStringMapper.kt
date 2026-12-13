package app.k9mail.feature.account.server.validation.ui

import androidx.compose.runtime.Composable
import app.k9mail.feature.account.common.resources.account_common_error_server_message
import app.k9mail.feature.account.server.validation.resources.Res
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_authentication
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_client_certificate_expired
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_client_certificate_retrieval_failure
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_details
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_missing_server_capability
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_missing_server_capability_details
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_network
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_server
import app.k9mail.feature.account.server.validation.resources.account_server_validation_error_unknown
import app.k9mail.feature.account.server.validation.ui.ServerValidationContract.Error
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import app.k9mail.feature.account.common.resources.Res as CommonRes

@Composable
internal fun Error.toResourceString(): String {
    return when (this) {
        is Error.CertificateError -> error("Handle CertificateError using ServerCertificateErrorScreen")

        is Error.AuthenticationError -> {
            buildErrorString(
                title = Res.string.account_server_validation_error_authentication,
                details = CommonRes.string.account_common_error_server_message,
                detailsMessage = serverMessage,
            )
        }

        is Error.NetworkError -> {
            buildErrorString(
                title = Res.string.account_server_validation_error_network,
                details = Res.string.account_server_validation_error_details,
                detailsMessage = exception.message,
            )
        }

        is Error.ServerError -> {
            buildErrorString(
                title = Res.string.account_server_validation_error_server,
                details = CommonRes.string.account_common_error_server_message,
                detailsMessage = serverMessage,
            )
        }

        is Error.UnknownError -> {
            buildErrorString(
                title = Res.string.account_server_validation_error_unknown,
                details = Res.string.account_server_validation_error_details,
                detailsMessage = message,
            )
        }

        Error.ClientCertificateExpired -> {
            stringResource(Res.string.account_server_validation_error_client_certificate_expired)
        }

        Error.ClientCertificateRetrievalFailure -> {
            stringResource(Res.string.account_server_validation_error_client_certificate_retrieval_failure)
        }

        is Error.MissingServerCapabilityError -> {
            buildErrorString(
                title = Res.string.account_server_validation_error_missing_server_capability,
                details = Res.string.account_server_validation_error_missing_server_capability_details,
                detailsMessage = capabilityName,
            )
        }
    }
}

@Composable
private fun buildErrorString(
    title: StringResource,
    details: StringResource,
    detailsMessage: String?,
): String {
    val titleString = stringResource(title)
    return if (detailsMessage != null) {
        "$titleString\n\n${stringResource(details, detailsMessage)}"
    } else {
        titleString
    }
}
