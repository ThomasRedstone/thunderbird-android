package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.graphics.vector.ImageVector
import net.thunderbird.feature.account.avatar.AvatarIcon
import net.thunderbird.feature.account.avatar.AvatarIconCatalog
import net.thunderbird.feature.account.avatar.DefaultAvatarIconCatalog
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigLoader
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigWriter
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import org.koin.dsl.module

/** Binds [UtDrawerSource] as the host side of Thunderbird's drawer (`featureNavigationDrawerDropdownDiModule`). */
internal val utDrawerDiModule = module {
    single {
        UtDrawerSource(getOrNull(), getOrNull<UtMessageStoreProvider>()?.let(::StoreDrawerFolderCounts))
    }
    single<UseCase.GetDisplayAccounts> { get<UtDrawerSource>() }
    single<UseCase.GetDisplayFoldersForAccount> { get<UtDrawerSource>() }
    single<UseCase.SyncAllAccounts> { get<UtDrawerSource>() }
    single<UseCase.SyncAccount> { UseCase.SyncAccount { get<UtDrawerSource>().syncAccount(it) } }
    single<DrawerConfigLoader> { get<UtDrawerSource>() }
    single<DrawerConfigWriter> { get<UtDrawerSource>() }

    // The drawer's unified account is drawn with a catalog icon (`Avatar.Icon`); mail accounts use monograms.
    single<AvatarIconCatalog<AvatarIcon<ImageVector>>> { DefaultAvatarIconCatalog() }
}
