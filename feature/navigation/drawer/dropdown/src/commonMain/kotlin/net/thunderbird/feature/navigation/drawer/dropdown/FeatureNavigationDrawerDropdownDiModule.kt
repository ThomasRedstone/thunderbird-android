package net.thunderbird.feature.navigation.drawer.dropdown

import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.GetDisplayTreeFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.GetDrawerConfig
import net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase.SaveDrawerConfig
import net.thunderbird.feature.navigation.drawer.dropdown.ui.DrawerViewModel
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val featureNavigationDrawerDropdownDiModule: Module = module {
    includes(featureNavigationDrawerDropdownPlatformDiModule)

    single<UseCase.GetDrawerConfig> {
        GetDrawerConfig(
            configLoader = get(),
        )
    }
    single<UseCase.SaveDrawerConfig> {
        SaveDrawerConfig(
            drawerConfigWriter = get(),
        )
    }

    single<UseCase.GetDisplayTreeFolder> {
        GetDisplayTreeFolder(
            logger = get(),
        )
    }

    viewModel {
        DrawerViewModel(
            getDrawerConfig = get(),
            getDisplayAccounts = get(),
            getDisplayFoldersForAccount = get(),
            getDisplayTreeFolder = get(),
            syncAccount = get(),
            syncAllAccounts = get(),
        )
    }
}
