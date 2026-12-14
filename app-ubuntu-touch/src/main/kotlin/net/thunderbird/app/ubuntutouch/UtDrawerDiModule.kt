package net.thunderbird.app.ubuntutouch

import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigLoader
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigWriter
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import org.koin.dsl.module

/** Binds [UtDrawerSource] as the host side of Thunderbird's drawer (`featureNavigationDrawerDropdownDiModule`). */
internal val utDrawerDiModule = module {
    single {
        UtDrawerSource(getOrNull<UtMessageStoreProvider>()?.let(::StoreDrawerFolderCounts))
    }
    single<UseCase.GetDisplayAccounts> { get<UtDrawerSource>() }
    single<UseCase.GetDisplayFoldersForAccount> { get<UtDrawerSource>() }
    single<UseCase.SyncAllAccounts> { get<UtDrawerSource>() }
    single<UseCase.SyncAccount> { UseCase.SyncAccount { get<UtDrawerSource>().syncAccount(it) } }
    single<DrawerConfigLoader> { get<UtDrawerSource>() }
    single<DrawerConfigWriter> { get<UtDrawerSource>() }
}
