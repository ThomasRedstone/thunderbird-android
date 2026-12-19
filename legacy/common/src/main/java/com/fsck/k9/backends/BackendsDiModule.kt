package com.fsck.k9.backends

import com.fsck.k9.backend.syncBackendDiModule
import com.fsck.k9.backend.imap.BackendIdleRefreshManager
import com.fsck.k9.backend.imap.SystemAlarmManager
import com.fsck.k9.mail.oauth.OAuth2TokenProviderFactory
import com.fsck.k9.mail.store.imap.IdleRefreshManager
import net.thunderbird.backend.api.BackendFactory
import org.koin.core.qualifier.named
import org.koin.dsl.module

internal val backendsDiModule = module {
    includes(syncBackendDiModule)

    single<Map<String, BackendFactory>>(named("backendFactories")) {
        val developmentBackends = get<Map<String, BackendFactory>>(named("developmentBackends"))
        mapOf(
            "imap" to get<ImapBackendFactory>(),
            "pop3" to get<Pop3BackendFactory>(),
        ) + developmentBackends
    }
    single<ImapBackendFactory> {
        DefaultImapBackendFactory(
            accountManager = get(),
            powerManager = get(),
            idleRefreshManager = get(),
            backendStorageFactory = get(),
            trustedSocketFactory = get(),
            oAuth2TokenProviderCreator = { accountId ->
                RealOAuth2TokenProvider(
                    context = get(),
                    authStateStorage = AccountAuthStateStorage(get(), accountId),
                    logger = get(),
                    engineFactory = get(),
                )
            },
            clientInfoAppName = get(named("ClientInfoAppName")),
            clientInfoAppVersion = get(named("ClientInfoAppVersion")),
            logger = get(),
            imapStoreFactory = get(),
        )
    }
    single<SystemAlarmManager> { AndroidAlarmManager(context = get(), alarmManager = get(), logger = get()) }
    single<IdleRefreshManager> { BackendIdleRefreshManager(alarmManager = get()) }
    single<Pop3BackendFactory> {
        DefaultPop3BackendFactory(
            accountManager = get(),
            backendStorageFactory = get(),
            trustedSocketFactory = get(),
            logger = get(),
        )
    }
    single<OAuth2TokenProviderFactory> { RealOAuth2TokenProviderFactory(
            context = get(),
            logger = get(),
            engineFactory = get(),
        ) }
}
