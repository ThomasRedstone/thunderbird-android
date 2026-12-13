package app.k9mail.feature.account.oauth.domain.entity

// OAuth is not supported on desktop JVM. These types exist only so common code compiles; they are never created.

actual class OAuthIntent private constructor()

actual class OAuthAuthorizationResponse private constructor()

actual class OAuthAuthorizationException : Exception()

actual class OAuthLaunchException : RuntimeException()
