package net.thunderbird.feature.account.settings.impl.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.core.common.provider.AppNameProvider
import net.thunderbird.core.ui.contract.mvi.observe
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.core.ui.setting.Settings
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsContent
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsId
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.advanced.AdvancedFetchingMailSettingsContent
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsContent
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingContent
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingContract
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsContent
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsId
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsViewModel
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/*
 * Platform neutral hosts for Thunderbird's per account reading, fetching, sending and search screens.
 *
 * Android wraps the same content in its own `*Screen` composables with activity and launcher effects. Other platforms
 * use these hosts and supply the effects as callbacks. Rows that lead to a screen the platform does not have are left
 * out, so nothing in the list is a dead end.
 */

/** Thunderbird's "Reading mail" account settings. [onAccountRemove] runs after the user confirms removal. */
@Composable
fun AccountReadingMailSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    onAccountRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinViewModel<ReadingMailSettingsViewModel> { parametersOf(accountId) }
    val (state, dispatch) = viewModel.observe { onBack() }
    ReadingMailSettingsContent(
        state = state.value,
        onEvent = { dispatch(it) },
        onAccountRemove = onAccountRemove,
        provider = koinInject<SettingViewProvider>(),
        builder = koinInject<ReadingMailSettingsContract.SettingsBuilder>(),
        appNameProvider = koinInject<AppNameProvider>(),
        modifier = modifier,
    )
}

/**
 * Thunderbird's "Fetching mail" account settings.
 *
 * @param onEditIncomingServer Opens the incoming server editor. The row is left out when this is `null`.
 * @param onShowMore Shows the advanced fetching page, shown by [AccountAdvancedFetchingMailSettingsHost].
 */
@Composable
fun AccountFetchingMailSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    onAccountRemove: () -> Unit,
    onShowMore: () -> Unit,
    modifier: Modifier = Modifier,
    onEditIncomingServer: (() -> Unit)? = null,
) {
    val viewModel = koinViewModel<FetchingMailSettingsViewModel> { parametersOf(accountId) }
    val (state, dispatch) = viewModel.observe { effect ->
        when (effect) {
            FetchingMailSettingsContract.Effect.NavigateBack -> onBack()
            FetchingMailSettingsContract.Effect.NavigateToIncomingServerSettings -> onEditIncomingServer?.invoke()
            FetchingMailSettingsContract.Effect.NavigateToAdvancedFetchingMailSettings -> onShowMore()
        }
    }
    val builder = koinInject<FetchingMailSettingsContract.SettingsBuilder>()
    val shown = remember(builder, onEditIncomingServer) {
        val hidden = if (onEditIncomingServer == null) setOf(FetchingMailSettingsId.IN_COMING_SERVER) else emptySet()
        WithoutFetchingRows(builder, hidden)
    }
    FetchingMailSettingsContent(
        state = state.value,
        onEvent = { dispatch(it) },
        onAccountRemove = onAccountRemove,
        provider = koinInject<SettingViewProvider>(),
        builder = shown,
        appNameProvider = koinInject<AppNameProvider>(),
        modifier = modifier,
    )
}

/** Thunderbird's advanced fetching page: deletion handling, push folder limit and idle refresh. */
@Composable
fun AccountAdvancedFetchingMailSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinViewModel<FetchingMailSettingsViewModel> { parametersOf(accountId) }
    val (state, dispatch) = viewModel.observe { effect ->
        if (effect == FetchingMailSettingsContract.Effect.NavigateBack) onBack()
    }
    AdvancedFetchingMailSettingsContent(
        state = state.value,
        onEvent = { dispatch(it) },
        provider = koinInject<SettingViewProvider>(),
        builder = koinInject<FetchingMailSettingsContract.SettingsBuilder>(),
        modifier = modifier,
    )
}

/**
 * Thunderbird's "Sending mail" account settings. The rows that open composition defaults, identities and the outgoing
 * server editor are left out unless the matching callback is given.
 */
@Composable
fun AccountSendingMailSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    onAccountRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCompositionDefaults: (() -> Unit)? = null,
    onManageIdentities: (() -> Unit)? = null,
    onEditOutgoingServer: (() -> Unit)? = null,
) {
    val viewModel = koinViewModel<SendingMailSettingsViewModel> { parametersOf(accountId) }
    val (state, dispatch) = viewModel.observe { effect ->
        when (effect) {
            SendingMailSettingContract.Effect.NavigateBack -> onBack()
            SendingMailSettingContract.Effect.NavigateToCompositionDefaults -> onOpenCompositionDefaults?.invoke()
            SendingMailSettingContract.Effect.NavigateToManageIdentities -> onManageIdentities?.invoke()
            SendingMailSettingContract.Effect.NavigateToOutGoingServerSettings -> onEditOutgoingServer?.invoke()
        }
    }
    val builder = koinInject<SendingMailSettingContract.SettingsBuilder>()
    val shown = remember(builder, onOpenCompositionDefaults, onManageIdentities, onEditOutgoingServer) {
        val hidden = buildSet {
            if (onOpenCompositionDefaults == null) add(SendingMailSettingsId.COMPOSITION_DEFAULT)
            if (onManageIdentities == null) add(SendingMailSettingsId.MANAGE_IDENTITIES)
            if (onEditOutgoingServer == null) add(SendingMailSettingsId.OUTGOING_SERVER)
        }
        WithoutSendingRows(builder, hidden)
    }
    SendingMailSettingsContent(
        state = state.value,
        onEvent = { dispatch(it) },
        onAccountRemove = onAccountRemove,
        provider = koinInject<SettingViewProvider>(),
        builder = shown,
        appNameProvider = koinInject<AppNameProvider>(),
        modifier = modifier,
    )
}

/** Thunderbird's "Search" account settings (the server search result limit). */
@Composable
fun AccountSearchSettingsHost(
    accountId: AccountId,
    onBack: () -> Unit,
    onAccountRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = koinViewModel<SearchSettingsViewModel> { parametersOf(accountId) }
    val (state, dispatch) = viewModel.observe { onBack() }
    SearchSettingContent(
        state = state.value,
        onEvent = { dispatch(it) },
        onAccountRemove = onAccountRemove,
        provider = koinInject<SettingViewProvider>(),
        appNameProvider = koinInject<AppNameProvider>(),
        builder = koinInject<SearchSettingsContract.SettingsBuilder>(),
        modifier = modifier,
    )
}

private class WithoutFetchingRows(
    private val delegate: FetchingMailSettingsContract.SettingsBuilder,
    private val hidden: Set<String>,
) : FetchingMailSettingsContract.SettingsBuilder {
    override fun buildCoreFetchingMailSettings(
        state: FetchingMailSettingsContract.State,
        onEvent: (FetchingMailSettingsContract.Event) -> Unit,
    ): Settings = delegate.buildCoreFetchingMailSettings(state, onEvent).without(hidden)

    override fun buildAdvancedFetchingMailSettings(
        state: FetchingMailSettingsContract.State,
        onEvent: (FetchingMailSettingsContract.Event) -> Unit,
    ): Settings = delegate.buildAdvancedFetchingMailSettings(state, onEvent).without(hidden)
}

private class WithoutSendingRows(
    private val delegate: SendingMailSettingContract.SettingsBuilder,
    private val hidden: Set<String>,
) : SendingMailSettingContract.SettingsBuilder {
    override fun buildSettings(
        state: SendingMailSettingContract.State,
        onEvent: (SendingMailSettingContract.Event) -> Unit,
    ): Settings = delegate.buildSettings(state, onEvent).without(hidden)
}

private fun Settings.without(hidden: Set<String>): Settings =
    if (hidden.isEmpty()) this else filterNot { it.id in hidden }.toImmutableList()
