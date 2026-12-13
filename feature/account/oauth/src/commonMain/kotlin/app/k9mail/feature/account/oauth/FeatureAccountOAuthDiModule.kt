package app.k9mail.feature.account.oauth

import app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract.UseCase
import app.k9mail.feature.account.oauth.domain.usecase.CheckIsGoogleSignIn
import app.k9mail.feature.account.oauth.domain.usecase.FinishOAuthSignIn
import app.k9mail.feature.account.oauth.domain.usecase.GetOAuthRequestIntent
import app.k9mail.feature.account.oauth.ui.AccountOAuthContract
import app.k9mail.feature.account.oauth.ui.AccountOAuthViewModel
import net.thunderbird.core.common.coreCommonDiModule
import org.koin.core.module.Module
import org.koin.dsl.module

val featureAccountOAuthDiModule: Module = module {
    includes(coreCommonDiModule, featureAccountOAuthPlatformDiModule)

    factory<UseCase.GetOAuthRequestIntent> {
        GetOAuthRequestIntent(
            repository = get(),
            configurationProvider = get(),
        )
    }

    factory<UseCase.FinishOAuthSignIn> { FinishOAuthSignIn(repository = get()) }

    factory<UseCase.CheckIsGoogleSignIn> { CheckIsGoogleSignIn() }

    factory<AccountOAuthContract.ViewModel> {
        AccountOAuthViewModel(
            getOAuthRequestIntent = get(),
            finishOAuthSignIn = get(),
            checkIsGoogleSignIn = get(),
            logger = get(),
        )
    }
}

/**
 * Platform-specific bindings: [app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract.AuthorizationRepository]
 * and [app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract.AuthorizationStateRepository].
 * Android binds the AppAuth implementation; desktop JVM binds "OAuth not supported".
 */
internal expect val featureAccountOAuthPlatformDiModule: Module
