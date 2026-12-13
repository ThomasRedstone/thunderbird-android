package app.k9mail.feature.account.oauth.domain.entity

import android.content.ActivityNotFoundException
import android.content.Intent
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationResponse

actual typealias OAuthIntent = Intent

actual typealias OAuthAuthorizationResponse = AuthorizationResponse

actual typealias OAuthAuthorizationException = AuthorizationException

actual typealias OAuthLaunchException = ActivityNotFoundException
