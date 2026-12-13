package net.thunderbird.feature.navigation.drawer.dropdown

import net.thunderbird.feature.navigation.drawer.dropdown.data.UnifiedFolderRepository
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.GetDisplayAccounts
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.GetDisplayFoldersForAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.SyncAccount
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.SyncAllAccounts
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val featureNavigationDrawerDropdownPlatformDiModule: Module = module {

    single<DomainContract.UnifiedFolderRepository> {
        UnifiedFolderRepository(
            messageCountsProvider = get(),
        )
    }

    single<UseCase.GetDisplayAccounts> {
        GetDisplayAccounts(
            accountManager = get(),
            messageCountsProvider = get(),
            messageListRepository = get(),
            notificationStream = get(),
            featureFlagProvider = get(),
            avatarMapper = get(),
        )
    }

    single<UseCase.GetDisplayFoldersForAccount> {
        GetDisplayFoldersForAccount(
            displayFolderRepository = get(),
            unifiedFolderRepository = get(),
        )
    }

    single<UseCase.SyncAccount> {
        SyncAccount(
            messagingController = get(),
        )
    }

    single<UseCase.SyncAllAccounts> {
        SyncAllAccounts(
            messagingController = get(),
        )
    }
}
