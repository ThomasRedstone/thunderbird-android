package net.thunderbird.feature.navigation.drawer.dropdown

import org.koin.core.module.Module

/**
 * Platform specific bindings of the drawer's domain layer.
 *
 * Android binds the implementations that depend on the legacy modules (`GetDisplayAccounts`,
 * `GetDisplayFoldersForAccount`, `SyncAccount`, `SyncAllAccounts` and the unified folder repository).
 * JVM binds nothing: the host application has to provide the `DomainContract.UseCase` implementations itself.
 */
internal expect val featureNavigationDrawerDropdownPlatformDiModule: Module
