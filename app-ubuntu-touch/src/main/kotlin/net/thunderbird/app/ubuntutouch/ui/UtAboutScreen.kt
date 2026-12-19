package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.UtAboutInfo
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_about_action
import net.thunderbird.app.ubuntutouch.resources.ut_about_app_license
import net.thunderbird.app.ubuntutouch.resources.ut_about_authors
import net.thunderbird.app.ubuntutouch.resources.ut_about_authors_k9
import net.thunderbird.app.ubuntutouch.resources.ut_about_authors_thunderbird
import net.thunderbird.app.ubuntutouch.resources.ut_about_license
import net.thunderbird.app.ubuntutouch.resources.ut_about_project_title
import net.thunderbird.app.ubuntutouch.resources.ut_about_version
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingViewProvider
import org.jetbrains.compose.resources.stringResource

/**
 * Thunderbird's About page for the click: version, authors and licence as in Thunderbird's AboutFragment.
 * Everything shown is read from the click itself; no row opens a link or touches the network.
 */
@Composable
internal fun UtAboutPage(
    provider: SettingViewProvider,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    info: UtAboutInfo = remember { UtAboutInfo.load() },
) {
    val labels = AboutLabels(
        title = stringResource(Res.string.ut_about_action),
        version = stringResource(Res.string.ut_about_version),
        project = stringResource(Res.string.ut_about_project_title),
        authors = stringResource(Res.string.ut_about_authors),
        authorNames = listOf(
            stringResource(Res.string.ut_about_authors_thunderbird),
            stringResource(Res.string.ut_about_authors_k9),
        ),
        licence = stringResource(Res.string.ut_about_license),
        appLicence = stringResource(Res.string.ut_about_app_license),
    )
    provider.SettingView(
        title = labels.title,
        settings = aboutSettings(labels, info),
        onSettingValueChange = {},
        onBack = onBack,
        modifier = modifier,
    )
}

internal class AboutLabels(
    val title: String,
    val version: String,
    val project: String,
    val authors: String,
    val authorNames: List<String>,
    val licence: String,
    val appLicence: String,
)

internal fun aboutSettings(labels: AboutLabels, info: UtAboutInfo): ImmutableList<Setting> = buildList<Setting> {
    add(textRow("about_version", labels.version, info.version))
    add(textRow("about_click", info.clickName, ""))
    add(SettingDecoration.SectionDivider("about_project_divider"))
    add(SettingDecoration.SectionHeader("about_project_header", { labels.project }))
    add(textRow("about_authors", labels.authors, labels.authorNames.joinToString(", ")))
    add(SettingDecoration.SectionDivider("about_licence_divider"))
    add(SettingDecoration.SectionHeader("about_licence_header", { labels.licence }))
    add(textRow("about_app_licence", labels.appLicence, ""))
    add(textRow("about_licence_file", info.licenceFirstLine, ""))
}.toImmutableList()

private fun textRow(id: String, title: String, value: String): Setting =
    SettingValue.ActionText(id = id, title = { title }, value = value, onClick = {})
