package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.k9mail.feature.account.edit.ui.server.settings.EditIncomingServerSettingsNavHost
import app.k9mail.feature.account.edit.ui.server.settings.EditOutgoingServerSettingsNavHost
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtIdentityStore
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_about_action
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_app_name
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_everything
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_message_count
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_nothing
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_senders
import net.thunderbird.app.ubuntutouch.resources.ut_lock_screen_title
import net.thunderbird.app.ubuntutouch.resources.ut_notify_label
import net.thunderbird.app.ubuntutouch.resources.ut_notify_self_label
import net.thunderbird.app.ubuntutouch.resources.ut_notify_self_summary
import net.thunderbird.app.ubuntutouch.resources.ut_notify_summary
import net.thunderbird.app.ubuntutouch.resources.ut_switch_off
import net.thunderbird.app.ubuntutouch.resources.ut_switch_on
import net.thunderbird.app.ubuntutouch.resources.ut_title_folders
import net.thunderbird.app.ubuntutouch.settings.UT_GENERAL_SETTING_KEYS
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtGeneralPreferences
import net.thunderbird.app.ubuntutouch.settings.UtPreferencesGeneralSettingsManager
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.ui.setting.Setting
import net.thunderbird.core.ui.setting.SettingDecoration
import net.thunderbird.core.ui.setting.SettingValue
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.AccountAdvancedFetchingMailSettingsHost
import net.thunderbird.feature.account.settings.impl.ui.AccountFetchingMailSettingsHost
import net.thunderbird.feature.account.settings.impl.ui.AccountReadingMailSettingsHost
import net.thunderbird.feature.account.settings.impl.ui.AccountSearchSettingsHost
import net.thunderbird.feature.account.settings.impl.ui.AccountSendingMailSettingsHost
import net.thunderbird.feature.account.settings.impl.ui.folders.RoleFolder
import net.thunderbird.feature.account.settings.impl.ui.general.AccountGeneralSettingsHost
import net.thunderbird.feature.account.settings.resources.account_settings_composition
import net.thunderbird.feature.account.settings.resources.account_settings_fetching_mail
import net.thunderbird.feature.account.settings.resources.account_settings_incoming_label
import net.thunderbird.feature.account.settings.resources.account_settings_outgoing_label
import net.thunderbird.feature.account.settings.resources.account_settings_reading_mail
import net.thunderbird.feature.account.settings.resources.account_settings_search_action
import net.thunderbird.feature.settings.general.GeneralSettingsDefinitions
import net.thunderbird.feature.settings.general.GeneralSettingsPreferenceMapping
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import net.thunderbird.feature.account.settings.resources.Res as SettingsRes

private sealed interface SettingsPage {
    data object Root : SettingsPage
    data object About : SettingsPage
    data class Account(val id: AccountId) : SettingsPage
    data class Profile(val id: AccountId) : SettingsPage
    data class Folders(val id: AccountId) : SettingsPage
    data class Folder(val id: AccountId, val folder: RoleFolder) : SettingsPage
    data class Reading(val id: AccountId) : SettingsPage
    data class Fetching(val id: AccountId) : SettingsPage
    data class FetchingAdvanced(val id: AccountId) : SettingsPage
    data class Sending(val id: AccountId) : SettingsPage
    data class Identities(val id: AccountId) : SettingsPage
    data class Search(val id: AccountId) : SettingsPage
    data class IncomingServer(val id: AccountId) : SettingsPage
    data class OutgoingServer(val id: AccountId) : SettingsPage
}

/**
 * Thunderbird's settings on Ubuntu Touch: app wide general settings, the account list, and per account settings.
 *
 * The profile page is the shared Thunderbird account general settings screen. The other rows are built with the
 * same setting framework so the whole tree looks and behaves like Thunderbird's.
 */
@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // One navigation host over every settings page.
internal fun UtSettingsScreen(
    accounts: UtAccountManager,
    preferences: UtGeneralPreferences,
    provider: SettingViewProvider,
    notificationSettings: UtAccountNotificationSettings,
    folderSettings: FolderSettingsSources,
    onClose: () -> Unit,
    identityStore: UtIdentityStore,
    keyboard: MaliitKeyboard?,
    onPushContentChange: () -> Unit,
    modifier: Modifier = Modifier,
    fixPasswordOf: AccountId? = null,
) {
    var page by remember {
        mutableStateOf<SettingsPage>(fixPasswordOf?.let { SettingsPage.IncomingServer(it) } ?: SettingsPage.Root)
    }
    val theme by preferences.theme.collectAsState()
    val messageList by preferences.messageList.collectAsState()
    val generalDefinitions = remember(preferences) {
        GeneralSettingsDefinitions(
            GeneralSettingsPreferenceMapping(UtPreferencesGeneralSettingsManager(preferences)),
        ) { resource -> runBlocking { getString(resource) } }
    }
    val sharedSettings = remember(generalDefinitions, theme, messageList) {
        generalDefinitions.settings(UT_GENERAL_SETTING_KEYS)
    }
    val lockScreen by preferences.lockScreenNotificationVisibility.collectAsState()
    val sharedSync by preferences.sharedSync.collectAsState()
    val aboutTitle = stringResource(Res.string.ut_about_action)
    val lockScreenTitle = stringResource(Res.string.ut_lock_screen_title)
    val lockScreenLabels = LockScreenNotificationVisibility.entries.associateWith { it.label() }
    val accountList by accounts.observeAll().collectAsState(accounts.findAll())
    val scope = rememberCoroutineScope()
    var cleanupPending by remember { mutableStateOf(false) }
    suspend fun checkCleanup() {
        cleanupPending = withContext(Dispatchers.IO) {
            runCatching { accounts.hasPendingCredentialCleanup() }.getOrDefault(true)
        }
    }
    LaunchedEffect(accountList, page) { checkCleanup() }
    fun removeAccount(id: AccountId): () -> Unit = {
        page = SettingsPage.Root
        scope.launch(Dispatchers.IO) { accounts.delete(id) }
    }

    when (val current = page) {
        SettingsPage.Root -> provider.SettingView(
            title = "Settings",
            settings = rootSettings(
                shared = sharedSettings,
                lockScreen = LockScreenRow(lockScreenTitle, lockScreen, lockScreenLabels),
                sharedSync = sharedSync,
                accounts = accountList.map { it.id to it.displayName },
                onAccount = { page = SettingsPage.Account(it) },
                aboutTitle = aboutTitle,
                onAbout = { page = SettingsPage.About },
                cleanupPending = cleanupPending,
                onRetryCleanup = {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { accounts.cleanupUnusedCredentials() } }
                        checkCleanup()
                    }
                },
            ),
            onSettingValueChange = { setting ->
                val selected = (setting as? SettingValue.Select)?.value
                if (setting.id == SYNC_ENGINE_ID && selected != null) {
                    preferences.setSharedSync(selected.id.toBoolean())
                } else if (setting.id == LOCK_SCREEN_ID && selected != null) {
                    preferences.setLockScreenNotificationVisibility(
                        LockScreenNotificationVisibility.valueOf(selected.id),
                    )
                } else {
                    // Stored through the shared mapping; the screen follows the preference flows.
                    generalDefinitions.apply(setting)
                }
            },
            onBack = onClose,
            modifier = modifier,
        )

        SettingsPage.About -> UtAboutPage(provider, onBack = { page = SettingsPage.Root }, modifier = modifier)

        is SettingsPage.Account -> {
            val editable = accountList.firstOrNull { it.id == current.id }?.isOAuth == false
            AccountPage(
                title = accountList.firstOrNull { it.id == current.id }?.displayName ?: "Account",
                id = current.id,
                provider = provider,
                notificationSettings = notificationSettings,
                modifier = modifier,
                onBack = { page = SettingsPage.Root },
                onProfile = { page = SettingsPage.Profile(current.id) },
                onFolders = { page = SettingsPage.Folders(current.id) },
                onPushContentChange = onPushContentChange,
                onOpen = AccountScreens(
                    reading = { page = SettingsPage.Reading(current.id) },
                    fetching = { page = SettingsPage.Fetching(current.id) },
                    sending = { page = SettingsPage.Sending(current.id) },
                    search = { page = SettingsPage.Search(current.id) },
                    incomingServer = { page = SettingsPage.IncomingServer(current.id) }.takeIf { editable },
                    outgoingServer = { page = SettingsPage.OutgoingServer(current.id) }.takeIf { editable },
                ),
            )
        }

        is SettingsPage.Profile -> AccountGeneralSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onManageFolders = { page = SettingsPage.Folders(current.id) },
            onCopyAccountId = {},
            modifier = modifier,
        )

        is SettingsPage.Folders -> UtFoldersPage(
            title = stringResource(Res.string.ut_title_folders),
            account = current.id,
            sources = folderSettings,
            provider = provider,
            onOpenFolder = { page = SettingsPage.Folder(current.id, it) },
            onBack = { page = SettingsPage.Account(current.id) },
            modifier = modifier,
        )

        is SettingsPage.Reading -> AccountReadingMailSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onAccountRemove = removeAccount(current.id),
            modifier = modifier,
        )

        is SettingsPage.Fetching -> AccountFetchingMailSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onAccountRemove = removeAccount(current.id),
            onShowMore = { page = SettingsPage.FetchingAdvanced(current.id) },
            modifier = modifier,
        )

        is SettingsPage.FetchingAdvanced -> AccountAdvancedFetchingMailSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Fetching(current.id) },
            modifier = modifier,
        )

        is SettingsPage.Sending -> AccountSendingMailSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onAccountRemove = removeAccount(current.id),
            onManageIdentities = { page = SettingsPage.Identities(current.id) },
            modifier = modifier,
        )

        is SettingsPage.IncomingServer -> EditIncomingServerSettingsNavHost(
            accountUuid = current.id.value.toString(),
            onFinish = { page = SettingsPage.Account(current.id) },
            onBack = { page = SettingsPage.Account(current.id) },
        )

        is SettingsPage.OutgoingServer -> EditOutgoingServerSettingsNavHost(
            accountUuid = current.id.value.toString(),
            onFinish = { page = SettingsPage.Account(current.id) },
            onBack = { page = SettingsPage.Account(current.id) },
        )

        is SettingsPage.Identities -> {
            val owner = accounts.findById(current.id)
            if (owner == null) {
                page = SettingsPage.Root
            } else {
                IdentitySettingsScreen(
                    identityStore,
                    owner,
                    keyboard,
                    onBack = { page = SettingsPage.Sending(current.id) },
                    modifier = modifier,
                )
            }
        }

        is SettingsPage.Search -> AccountSearchSettingsHost(
            accountId = current.id,
            onBack = { page = SettingsPage.Account(current.id) },
            onAccountRemove = removeAccount(current.id),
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

private const val LOCK_SCREEN_ID = "lock_screen_notifications"
private const val SYNC_ENGINE_ID = "sync_engine"
private const val NOTIFY_ID = "account_notify"
private const val NOTIFY_SELF_ID = "account_notify_self"
private const val PUSH_CONTENT_ID = "account_push_content"

/** The lock screen privacy row: Thunderbird's title and option strings, resolved before the non-composable builder. */
private class LockScreenRow(
    val title: String,
    val value: LockScreenNotificationVisibility,
    val labels: Map<LockScreenNotificationVisibility, String>,
)

@Composable
private fun LockScreenNotificationVisibility.label(): String = stringResource(
    when (this) {
        LockScreenNotificationVisibility.NOTHING -> Res.string.ut_lock_screen_nothing
        LockScreenNotificationVisibility.APP_NAME -> Res.string.ut_lock_screen_app_name
        LockScreenNotificationVisibility.MESSAGE_COUNT -> Res.string.ut_lock_screen_message_count
        LockScreenNotificationVisibility.SENDERS -> Res.string.ut_lock_screen_senders
        LockScreenNotificationVisibility.EVERYTHING -> Res.string.ut_lock_screen_everything
    },
)

private fun lockScreenSetting(row: LockScreenRow): SettingValue.Select {
    fun option(visibility: LockScreenNotificationVisibility) =
        SettingValue.Select.SelectOption(visibility.name) { row.labels.getValue(visibility) }
    return SettingValue.Select(
        id = LOCK_SCREEN_ID,
        title = { row.title },
        displayValueAsSecondaryText = true,
        value = option(row.value),
        options = LockScreenNotificationVisibility.entries.map(::option).toImmutableList(),
    )
}

/** Thunderbird's per account "New mail notifications" switch, as an on/off choice like the theme row. */
private fun notifySetting(
    enabled: Boolean,
    title: String,
    summary: String,
    on: String,
    off: String,
    id: String = NOTIFY_ID,
) =
    SettingValue.Select(
        id = id,
        title = { title },
        description = { summary },
        displayValueAsSecondaryText = true,
        value = SettingValue.Select.SelectOption(enabled.toString()) { if (enabled) on else off },
        options = persistentListOf(
            SettingValue.Select.SelectOption(true.toString()) { on },
            SettingValue.Select.SelectOption(false.toString()) { off },
        ),
    )

/**
 * "Show sender and subject in push notifications": off by default. The note says what the user needs to know before
 * turning it on, which is that only the phone can read it.
 */
private fun pushContentSetting(enabled: Boolean, on: String, off: String) = SettingValue.Select(
    id = PUSH_CONTENT_ID,
    title = { "Show sender and subject in push notifications" },
    description = {
        "Content is encrypted end to end and passes through UBports' push server only as ciphertext. " +
            "Needs the push relay."
    },
    displayValueAsSecondaryText = true,
    value = SettingValue.Select.SelectOption(enabled.toString()) { if (enabled) on else off },
    options = persistentListOf(
        SettingValue.Select.SelectOption(true.toString()) { on },
        SettingValue.Select.SelectOption(false.toString()) { off },
    ),
)

/** Which sync engine runs. The older UT session sync stays available as a way back; either applies after a restart. */
private fun syncEngineSetting(shared: Boolean): SettingValue.Select {
    fun option(value: Boolean) = SettingValue.Select.SelectOption(value.toString()) {
        if (value) "Thunderbird sync engine" else "Previous Ubuntu Touch sync"
    }
    return SettingValue.Select(
        id = SYNC_ENGINE_ID,
        title = { "Sync engine" },
        description = { "Takes effect the next time the app starts." },
        displayValueAsSecondaryText = true,
        value = option(shared),
        options = persistentListOf(option(true), option(false)),
    )
}

private fun rootSettings(
    shared: List<Setting>,
    lockScreen: LockScreenRow,
    sharedSync: Boolean,
    accounts: List<Pair<AccountId, String>>,
    onAccount: (AccountId) -> Unit,
    aboutTitle: String,
    onAbout: () -> Unit,
    cleanupPending: Boolean,
    onRetryCleanup: () -> Unit,
): ImmutableList<Setting> = buildList<Setting> {
    addAll(shared)
    add(SettingDecoration.SectionDivider("ubuntu_touch_divider"))
    add(SettingDecoration.SectionHeader("ubuntu_touch_header", { "Ubuntu Touch" }))
    add(lockScreenSetting(lockScreen))
    add(syncEngineSetting(sharedSync))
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
    if (cleanupPending) {
        add(
            SettingValue.ActionText(
                id = "retry_credential_cleanup",
                title = { "Retry credential cleanup (unlock the system keyring first)" },
                value = "",
                onClick = onRetryCleanup,
            ),
        )
    }
    add(SettingDecoration.SectionDivider("about_divider"))
    add(SettingValue.ActionText(id = "about", title = { aboutTitle }, value = "", onClick = onAbout))
}.toImmutableList()

/** The push content row and what choosing it does: save the choice, then tell the relay. */
private class PushContentChoice(val row: SettingValue.Select, val choose: (Setting) -> Unit)

@Composable
private fun rememberPushContent(
    id: AccountId,
    notificationSettings: UtAccountNotificationSettings,
    onChange: () -> Unit,
): PushContentChoice {
    val scope = rememberCoroutineScope()
    val stored by produceState(false, id) {
        value = withContext(Dispatchers.IO) { notificationSettings.showsPushContent(id) }
    }
    var chosen by remember(id, stored) { mutableStateOf(stored) }
    val row = pushContentSetting(
        chosen,
        stringResource(Res.string.ut_switch_on),
        stringResource(Res.string.ut_switch_off),
    )
    return PushContentChoice(row) { setting ->
        (setting as? SettingValue.Select)?.value?.id?.toBooleanStrictOrNull()?.let { picked ->
            chosen = picked
            scope.launch(Dispatchers.IO) {
                notificationSettings.setShowsPushContent(id, picked)
                onChange()
            }
        }
    }
}

@Suppress("LongMethod")
@Composable
private fun AccountPage(
    title: String,
    id: AccountId,
    provider: SettingViewProvider,
    notificationSettings: UtAccountNotificationSettings,
    onBack: () -> Unit,
    onProfile: () -> Unit,
    onFolders: () -> Unit,
    onOpen: AccountScreens,
    onPushContentChange: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val notify by produceState(true, id) {
        value = withContext(Dispatchers.IO) { notificationSettings.isEnabled(id) }
    }
    var notifyChosen by remember(id, notify) { mutableStateOf(notify) }
    val notifySelf by produceState(true, id) {
        value = withContext(Dispatchers.IO) { notificationSettings.notifiesForOwnMessages(id) }
    }
    var notifySelfChosen by remember(id, notifySelf) { mutableStateOf(notifySelf) }
    val pushContent = rememberPushContent(id, notificationSettings, onPushContentChange)
    val notifySelfRow = notifySetting(
        notifySelfChosen,
        stringResource(Res.string.ut_notify_self_label),
        stringResource(Res.string.ut_notify_self_summary),
        stringResource(Res.string.ut_switch_on),
        stringResource(Res.string.ut_switch_off),
        id = NOTIFY_SELF_ID,
    )
    val notifyRow = notifySetting(
        notifyChosen,
        stringResource(Res.string.ut_notify_label),
        stringResource(Res.string.ut_notify_summary),
        stringResource(Res.string.ut_switch_on),
        stringResource(Res.string.ut_switch_off),
    )
    provider.SettingView(
        title = title,
        settings = accountSettings(
            notifyRow,
            notifySelfRow,
            pushContent.row,
            onProfile,
            onFolders,
            AccountSettingTitles(
                stringResource(SettingsRes.string.account_settings_reading_mail),
                stringResource(SettingsRes.string.account_settings_fetching_mail),
                stringResource(SettingsRes.string.account_settings_composition),
                stringResource(SettingsRes.string.account_settings_search_action),
                stringResource(Res.string.ut_title_folders),
                stringResource(SettingsRes.string.account_settings_incoming_label),
                stringResource(SettingsRes.string.account_settings_outgoing_label),
            ),
            onOpen,
        ),
        onSettingValueChange = { setting ->
            if (setting.id == PUSH_CONTENT_ID) {
                pushContent.choose(setting)
            } else if (setting.id == NOTIFY_SELF_ID) {
                (setting as? SettingValue.Select)?.value?.id?.toBooleanStrictOrNull()?.let { picked ->
                    notifySelfChosen = picked
                    scope.launch(Dispatchers.IO) { notificationSettings.setNotifiesForOwnMessages(id, picked) }
                }
            } else if (setting.id == NOTIFY_ID) {
                (setting as? SettingValue.Select)?.value?.id?.toBooleanStrictOrNull()?.let { picked ->
                    notifyChosen = picked
                    scope.launch(Dispatchers.IO) { notificationSettings.setEnabled(id, picked) }
                }
            } else {
                Unit
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

/** Thunderbird's titles for the shared account screens, resolved before the non-composable row builder. */
private class AccountSettingTitles(
    val reading: String,
    val fetching: String,
    val sending: String,
    val search: String,
    val folders: String,
    val incoming: String,
    val outgoing: String,
)

/** Where each shared account screen opens. */
private class AccountScreens(
    val reading: () -> Unit,
    val fetching: () -> Unit,
    val sending: () -> Unit,
    val search: () -> Unit,
    val incomingServer: (() -> Unit)? = null,
    val outgoingServer: (() -> Unit)? = null,
)

private fun accountSettings(
    notify: SettingValue.Select,
    notifySelf: SettingValue.Select,
    pushContent: SettingValue.Select,
    onProfile: () -> Unit,
    onFolders: () -> Unit,
    titles: AccountSettingTitles,
    open: AccountScreens,
): ImmutableList<Setting> = (
    persistentListOf<Setting>(
        SettingValue.ActionText(
            id = "profile",
            title = { "Name, colour and avatar" },
            value = "",
            onClick = onProfile,
        ),
        SettingValue.ActionText(
            id = "folders",
            title = { titles.folders },
            description = { "Special folders, and which folders show and sync" },
            value = "",
            onClick = onFolders,
        ),
        SettingValue.ActionText(id = "reading_mail", title = { titles.reading }, value = "", onClick = open.reading),
        SettingValue.ActionText(id = "fetching_mail", title = { titles.fetching }, value = "", onClick = open.fetching),
        SettingValue.ActionText(id = "sending_mail", title = { titles.sending }, value = "", onClick = open.sending),
        SettingValue.ActionText(id = "search", title = { titles.search }, value = "", onClick = open.search),
    ) + listOfNotNull<Setting>(
        open.incomingServer?.let {
            SettingValue.ActionText(
                id = "incoming_server",
                title = { titles.incoming },
                description = { "Configure the incoming mail server" },
                value = "",
                onClick = it,
            )
        },
        open.outgoingServer?.let {
            SettingValue.ActionText(
                id = "outgoing_server",
                title = { titles.outgoing },
                description = { "Configure the outgoing mail (SMTP) server" },
                value = "",
                onClick = it,
            )
        },
        notify,
        notifySelf,
        pushContent,
    )
    ).toImmutableList()
