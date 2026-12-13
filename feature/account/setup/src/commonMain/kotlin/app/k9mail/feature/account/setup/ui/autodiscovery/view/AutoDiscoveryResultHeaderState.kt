package app.k9mail.feature.account.setup.ui.autodiscovery.view

import androidx.compose.ui.graphics.vector.ImageVector
import app.k9mail.feature.account.setup.resources.Res
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_header_subtitle_configuration_not_found
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_header_subtitle_configuration_trusted
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_header_subtitle_configuration_untrusted
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_result_header_title_configuration_not_found
import app.k9mail.feature.account.setup.resources.account_setup_auto_discovery_status_header_title_configuration_found
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import org.jetbrains.compose.resources.StringResource

enum class AutoDiscoveryResultHeaderState(
    val icon: ImageVector,
    val titleResourceId: StringResource,
    val subtitleResourceId: StringResource,
    val isExpandable: Boolean,
) {
    NoSettings(
        icon = Icons.Outlined.Info,
        titleResourceId = Res.string.account_setup_auto_discovery_result_header_title_configuration_not_found,
        subtitleResourceId = Res.string.account_setup_auto_discovery_result_header_subtitle_configuration_not_found,
        isExpandable = false,
    ),

    Trusted(
        icon = Icons.Outlined.Check,
        titleResourceId = Res.string.account_setup_auto_discovery_status_header_title_configuration_found,
        subtitleResourceId = Res.string.account_setup_auto_discovery_result_header_subtitle_configuration_trusted,
        isExpandable = true,
    ),

    Untrusted(
        icon = Icons.Outlined.Info,
        titleResourceId = Res.string.account_setup_auto_discovery_status_header_title_configuration_found,
        subtitleResourceId = Res.string.account_setup_auto_discovery_result_header_subtitle_configuration_untrusted,
        isExpandable = true,
    ),
}
