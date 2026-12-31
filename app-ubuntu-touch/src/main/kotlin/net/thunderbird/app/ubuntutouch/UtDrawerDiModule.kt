package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.settings.UtAccountLegacySettings
import net.thunderbird.feature.account.avatar.AvatarIcon
import net.thunderbird.feature.account.avatar.AvatarIconCatalog
import net.thunderbird.feature.account.avatar.DefaultAvatarIconCatalog
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigLoader
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.DrawerConfigWriter
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import org.koin.core.scope.Scope
import org.koin.dsl.module

/** Binds [UtDrawerSource] as the host side of Thunderbird's drawer (`featureNavigationDrawerDropdownDiModule`). */
internal val utDrawerDiModule = module {
    single {
        UtDrawerSource(getOrNull(), getOrNull(), getOrNull<UtMessageStoreProvider>()?.let { storeCounts(it) })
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

/**
 * The store's folders typed from the account's folder roles and Sent folder (Android's `FolderTypeMapper` over the
 * account's special folder ids), nested on the delimiter the engine learned from the server, with the Outbox.
 */
private fun Scope.storeCounts(stores: UtMessageStoreProvider): StoreDrawerFolderCounts {
    val accounts = getOrNull<UtAccountManager>()
    val database = getOrNull<MailDatabase>()
    val roles = database?.let { MailFolderRoleStore(it, stores) }
    val sent = database?.let { SentCopyStore(it, stores) }
    val legacy = getOrNull<UtAccountLegacySettings>()
    val outbox = UtOutboxFolders(stores)
    return StoreDrawerFolderCounts(
        stores,
        specialFolders = { id ->
            val account = accounts?.findById(id)
            val special = if (account == null || roles == null) emptyMap() else roles.read(account)
            special.entries.associate { (role, folder) -> role.folderType to folder } +
                listOfNotNull(sent?.target(id)?.let { FolderType.SENT to it })
        },
        delimiters = { id -> legacy?.folderPathDelimiter(id) },
        outbox = { id -> runBlocking { outbox.getOutboxFolderId(id) } },
    )
}
