package app.k9mail.feature.account.oauth

import app.k9mail.feature.account.oauth.data.UnsupportedAuthorizationRepository
import app.k9mail.feature.account.oauth.data.UnsupportedAuthorizationStateRepository
import app.k9mail.feature.account.oauth.domain.AccountOAuthDomainContract
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual val featureAccountOAuthPlatformDiModule: Module = module {
    factory<AccountOAuthDomainContract.AuthorizationRepository> {
        UnsupportedAuthorizationRepository(getOrNull<OAuthSignInHost>())
    }
    factory<AccountOAuthDomainContract.AuthorizationStateRepository> {
        UnsupportedAuthorizationStateRepository(getOrNull<OAuthSignInHost>())
    }
}
