package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.general.AccountGeneralSettingsHost

private sealed interface SettingsPage {
    data object Root : SettingsPage
    data class Account(val id: AccountId) : SettingsPage
    data class Profile(val id: AccountId) : SettingsPage
}

/**
 * Thunderbird's settings on Ubuntu Touch: app wide general settings, the account list, and per account settings.
 *
 * The profile page is the shared Thunderbird account general settings screen. The other rows are built with the
 * same setting framework so the whole tree looks and behaves like Thunderbird's.
 */
@Composable
internal fun UtSettingsScreen(
    accounts: UtAccountManager,
    preferences: UtGeneralPreferences,
    provider: SettingViewProvider,
    onClose: () -> Unit,
    onOpenSignatures: () -> Unit,
    onOpenMailbox: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf<SettingsPage>(SettingsPage.Root) }
    val theme by preferences.theme.collectAsState()
    val accountList by accounts.observeAll().collectAsState(accounts.findAll())

    when (val current = page) {
        SettingsPage.Root -> provider.SettingView(
            title = "Settings",
            settings = rootSettings(
                theme = theme,
                accounts = accountList.map { it.id to it.displayName },
                onAccount = { page = SettingsPage.Account(it) },
            ),
            onSettingValueChange = { setting ->
                val selected = (setting as? SettingValue.Select)?.value
                if (setting.id == THEME_ID && selected != null) {
                    preferences.setTheme(AppTheme.valueOf(selected.id))
                }
            },
            onBack = onClose,
            modifier = modifier,
        )

        is SettingsPage.Account -> provider.SettingView(
            title = accountList.firstOrNull { it.id == current.id }?.displayName ?: "Account",
            settings = accountSettings(
                onProfile = { page = SettingsPage.Profile(current.id) },
                onSignature = onOpenSignatures,
                onFolders = onOpenMailbox,
            ),
            onSettingValueChange = {},
            onBack = { page = SettingsPage.Root },
            modifier = modifier,
        )

        is SettingsPage.Profile -> AccountGeneralSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onManageFolders = onOpenMailbox,
            onCopyAccountId = {},
            modifier = modifier,
        )
    }
}

private const val THEME_ID = "theme"

private fun themeOption(theme: AppTheme) = SettingValue.Select.SelectOption(theme.name) {
    when (theme) {
        AppTheme.LIGHT -> "Light"
        AppTheme.DARK -> "Dark"
        AppTheme.FOLLOW_SYSTEM -> "Follow system"
    }
}

private fun rootSettings(
    theme: AppTheme,
    accounts: List<Pair<AccountId, String>>,
    onAccount: (AccountId) -> Unit,
): ImmutableList<Setting> = buildList<Setting> {
    add(SettingDecoration.SectionHeader("general_header", { "General" }))
    add(
        SettingValue.Select(
            id = THEME_ID,
            title = { "Theme" },
            displayValueAsSecondaryText = true,
            value = themeOption(theme),
            options = AppTheme.entries.map(::themeOption).toImmutableList(),
        ),
    )
    // Notifications need a push and notification service the client does not have, so they stay hidden.
    add(SettingDecoration.SectionDivider("accounts_divider"))
    add(SettingDecoration.SectionHeader("accounts_header", { "Accounts" }))
    accounts.forEach { (id, name) ->
        add(
            SettingValue.ActionText(
                id = "account_$id",
                title = { name },
                value = "",
                onClick = { onAccount(id) },
            ),
        )
    }
}.toImmutableList()

private fun accountSettings(
    onProfile: () -> Unit,
    onSignature: () -> Unit,
    onFolders: () -> Unit,
): ImmutableList<Setting> = persistentListOf(
    SettingValue.ActionText(
        id = "profile",
        title = { "Name, colour and avatar" },
        value = "",
        onClick = onProfile,
    ),
    SettingValue.ActionText(
        id = "signature",
        title = { "Signature" },
        description = { "Plain text signature for new drafts" },
        value = "",
        onClick = onSignature,
    ),
    SettingValue.ActionText(
        id = "folders",
        title = { "Folders" },
        description = { "Folder roles are set from Move / copy history in the mailbox" },
        value = "",
        onClick = onFolders,
    ),
    SettingValue.ActionText(
        id = "sync_interval",
        title = { "Sync interval" },
        description = { "Not configurable yet" },
        value = "Manual",
        onClick = {},
    ),
)
