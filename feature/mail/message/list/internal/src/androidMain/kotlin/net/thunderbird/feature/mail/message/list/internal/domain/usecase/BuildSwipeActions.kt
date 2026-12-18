package net.thunderbird.feature.mail.message.list.internal.domain.usecase

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.domain.DomainContract
import net.thunderbird.feature.mail.message.list.domain.usecase.SwipeActionAccount
import net.thunderbird.feature.mail.message.list.domain.usecase.buildSwipeActions

/** Android adapter: reads the legacy account list and settings; the mapping itself is shared in list/api. */
internal class BuildSwipeActions(
    generalSettingsManager: GeneralSettingsManager,
    private val accountManager: LegacyAccountManager,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + mainDispatcher),
) : DomainContract.UseCase.BuildSwipeActions {
    @OptIn(ExperimentalCoroutinesApi::class)
    val swipeActions: StateFlow<Map<AccountId, SwipeActions>> = generalSettingsManager.getConfigFlow()
        .flatMapConcat { config ->
            val defaultSwipeActions = config.interaction.swipeActions
            val shouldShowSetupArchiveFolderDialog = config.display.miscSettings.shouldShowSetupArchiveFolderDialog

            accountManager
                .observeAll()
                .map { accounts ->
                    buildSwipeActions(
                        defaults = defaultSwipeActions,
                        accounts = accounts.map(::LegacySwipeActionAccount),
                        shouldShowSetupArchiveFolderDialog = shouldShowSetupArchiveFolderDialog,
                    )
                }
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyMap(),
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun invoke(): StateFlow<Map<AccountId, SwipeActions>> = swipeActions
}

private class LegacySwipeActionAccount(private val account: LegacyAccount) : SwipeActionAccount {
    override val id: AccountId get() = account.id
    override val isPop3: Boolean get() = account.isIncomingServerPop3()
    override val hasArchiveFolder: Boolean get() = account.hasArchiveFolder()
}
