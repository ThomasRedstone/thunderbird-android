package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.settings.messageListSettingRows
import net.thunderbird.app.ubuntutouch.settings.with
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.AccountSyncIntervalSetting
import net.thunderbird.feature.account.settings.impl.ui.folders.RoleFolder
import net.thunderbird.feature.account.settings.impl.ui.general.AccountGeneralSettingsHost

private sealed interface SettingsPage {
    data object Root : SettingsPage
    data class Account(val id: AccountId) : SettingsPage
    data class Profile(val id: AccountId) : SettingsPage
    data class Folders(val id: AccountId) : SettingsPage
    data class Folder(val id: AccountId, val folder: RoleFolder) : SettingsPage
}

/**
 * Thunderbird's settings on Ubuntu Touch: app wide general settings, the account list, and per account settings.
 *
 * The profile page is the shared Thunderbird account general settings screen. The other rows are built with the
 * same setting framework so the whole tree looks and behaves like Thunderbird's.
 */
@Composable
@Suppress("LongMethod") // One navigation host over every settings page.
internal fun UtSettingsScreen(
    accounts: UtAccountManager,
    preferences: UtGeneralPreferences,
    provider: SettingViewProvider,
    syncSettings: UtAccountSyncSettings,
    syncInterval: AccountSyncIntervalSetting,
    folderSettings: FolderSettingsSources,
    onClose: () -> Unit,
    onOpenSignatures: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var page by remember { mutableStateOf<SettingsPage>(SettingsPage.Root) }
    val theme by preferences.theme.collectAsState()
    val messageList by preferences.messageList.collectAsState()
    val accountList by accounts.observeAll().collectAsState(accounts.findAll())

    when (val current = page) {
        SettingsPage.Root -> provider.SettingView(
            title = "Settings",
            settings = rootSettings(
                theme = theme,
                messageList = messageList,
                accounts = accountList.map { it.id to it.displayName },
                onAccount = { page = SettingsPage.Account(it) },
            ),
            onSettingValueChange = { setting ->
                val selected = (setting as? SettingValue.Select)?.value
                if (setting.id == THEME_ID && selected != null) {
                    preferences.setTheme(AppTheme.valueOf(selected.id))
                } else {
                    val updated = messageList.with(setting)
                    if (updated != messageList) preferences.setMessageList(updated)
                }
            },
            onBack = onClose,
            modifier = modifier,
        )

        is SettingsPage.Account -> AccountPage(
            title = accountList.firstOrNull { it.id == current.id }?.displayName ?: "Account",
            id = current.id,
            provider = provider,
            syncSettings = syncSettings,
            syncInterval = syncInterval,
            modifier = modifier,
            onBack = { page = SettingsPage.Root },
            onProfile = { page = SettingsPage.Profile(current.id) },
            onSignature = onOpenSignatures,
            onFolders = { page = SettingsPage.Folders(current.id) },
        )

        is SettingsPage.Profile -> AccountGeneralSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onManageFolders = { page = SettingsPage.Folders(current.id) },
            onCopyAccountId = {},
            modifier = modifier,
        )

        is SettingsPage.Folders -> UtFoldersPage(
            title = "Folders",
            account = current.id,
            sources = folderSettings,
            provider = provider,
            onOpenFolder = { page = SettingsPage.Folder(current.id, it) },
            onBack = { page = SettingsPage.Account(current.id) },
            modifier = modifier,
        )

        is SettingsPage.Folder -> UtFolderPage(
            account = current.id,
            folder = current.folder,
            sources = folderSettings,
            provider = provider,
            onBack = { page = SettingsPage.Folders(current.id) },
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
    messageList: UtMessageListSettings,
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
    add(SettingDecoration.SectionDivider("message_list_divider"))
    addAll(messageListSettingRows(messageList))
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

@Composable
private fun AccountPage(
    title: String,
    id: AccountId,
    provider: SettingViewProvider,
    syncSettings: UtAccountSyncSettings,
    syncInterval: AccountSyncIntervalSetting,
    onBack: () -> Unit,
    onProfile: () -> Unit,
    onSignature: () -> Unit,
    onFolders: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val minutes by produceState(UtAccountSyncSettings.NEVER, id) {
        value = withContext(Dispatchers.IO) { syncSettings.intervalMinutes(id) }
    }
    var chosen by remember(id, minutes) { mutableStateOf(minutes) }
    provider.SettingView(
        title = title,
        settings = accountSettings(syncInterval.setting(chosen), onProfile, onSignature, onFolders),
        onSettingValueChange = { setting ->
            syncInterval.minutes(setting)?.let { picked ->
                chosen = picked
                scope.launch(Dispatchers.IO) { syncSettings.setIntervalMinutes(id, picked) }
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

private fun accountSettings(
    syncInterval: SettingValue.Select,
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
        description = { "Special folders, and which folders show and sync" },
        value = "",
        onClick = onFolders,
    ),
    syncInterval,
)
