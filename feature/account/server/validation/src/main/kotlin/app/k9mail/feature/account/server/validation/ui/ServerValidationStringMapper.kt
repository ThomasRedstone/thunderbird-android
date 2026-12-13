package app.k9mail.feature.account.server.validation.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.k9mail.feature.account.common.resources.account_common_error_server_message
import app.k9mail.feature.account.server.validation.R
import app.k9mail.feature.account.server.validation.ui.ServerValidationContract.Error
import org.jetbrains.compose.resources.StringResource
import app.k9mail.feature.account.common.resources.Res as CommonRes
import org.jetbrains.compose.resources.stringResource as composeStringResource

@Composable
internal fun Error.toResourceString(): String {
    return when (this) {
        is Error.CertificateError -> error("Handle CertificateError using ServerCertificateErrorScreen")

        is Error.AuthenticationError -> {
            buildErrorString(
                titleResId = R.string.account_server_validation_error_authentication,
                details = CommonRes.string.account_common_error_server_message,
                detailsMessage = serverMessage,
            )
        }

        is Error.NetworkError -> {
            buildErrorString(
                titleResId = R.string.account_server_validation_error_network,
                detailsResId = R.string.account_server_validation_error_details,
                detailsMessage = exception.message,
            )
        }

        is Error.ServerError -> {
            buildErrorString(
                titleResId = R.string.account_server_validation_error_server,
                details = CommonRes.string.account_common_error_server_message,
                detailsMessage = serverMessage,
            )
        }

        is Error.UnknownError -> {
            buildErrorString(
                titleResId = R.string.account_server_validation_error_unknown,
                detailsResId = R.string.account_server_validation_error_details,
                detailsMessage = message,
            )
        }

        Error.ClientCertificateExpired -> {
            stringResource(R.string.account_server_validation_error_client_certificate_expired)
        }

        Error.ClientCertificateRetrievalFailure -> {
            stringResource(R.string.account_server_validation_error_client_certificate_retrieval_failure)
        }

        is Error.MissingServerCapabilityError -> {
            buildErrorString(
                titleResId = R.string.account_server_validation_error_missing_server_capability,
                detailsResId = R.string.account_server_validation_error_missing_server_capability_details,
                detailsMessage = capabilityName,
            )
        }
    }
}

@Composable
private fun buildErrorString(
    @StringRes titleResId: Int,
    @StringRes detailsResId: Int,
    detailsMessage: String?,
): String {
    val title = stringResource(titleResId)
    return if (detailsMessage != null) {
        "$title\n\n${stringResource(detailsResId, detailsMessage)}"
    } else {
        title
    }
}

@Composable
private fun buildErrorString(
    @StringRes titleResId: Int,
    details: StringResource,
    detailsMessage: String?,
): String {
    val title = stringResource(titleResId)
    return if (detailsMessage != null) {
        "$title\n\n${composeStringResource(details, detailsMessage)}"
    } else {
        title
    }
}
