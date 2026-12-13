package app.k9mail.feature.account.oauth

import org.koin.core.module.Module

/**
 * Platform-specific bindings: [app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract.AuthorizationRepository]
 * and [app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract.AuthorizationStateRepository].
 * Android binds the AppAuth implementation; desktop JVM binds "OAuth not supported".
 */
internal expect val featureAccountOAuthPlatformDiModule: Module
