package app.k9mail.feature.account.server.certificate.ui

import app.k9mail.feature.account.server.certificate.resources.Res
import app.k9mail.feature.account.server.certificate.resources.account_server_certificate_unknown_error_description_format
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import org.jetbrains.compose.resources.getString

class ServerCertificateStringsTest {

    @Test
    fun `unknown error description should substitute the server name`() = runTest {
        val result = getString(Res.string.account_server_certificate_unknown_error_description_format, "{placeHolder}")

        assertThat(result).contains("{placeHolder}")
        assertThat(result).doesNotContain("%")
    }
}
