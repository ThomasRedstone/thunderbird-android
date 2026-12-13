package net.thunderbird.feature.navigation.drawer.dropdown

import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Binds nothing on JVM.
 *
 * The Android implementations of `DomainContract.UseCase.GetDisplayAccounts`, `GetDisplayFoldersForAccount`,
 * `SyncAccount` and `SyncAllAccounts` and of `DomainContract.UnifiedFolderRepository` depend on the legacy
 * Android modules. The host application (e.g. the Ubuntu Touch app) provides its own implementations of these
 * `UseCase` interfaces (and `UnifiedFolderRepository` if it uses the unified folders) in its own Koin module.
 */
internal actual val featureNavigationDrawerDropdownPlatformDiModule: Module = module { }
