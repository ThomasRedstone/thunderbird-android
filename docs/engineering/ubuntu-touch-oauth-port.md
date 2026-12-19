# Ubuntu Touch OAuth port: inventory

Scope: the OAuth and credential classes in `app-ubuntu-touch` (package `net.thunderbird.app.ubuntutouch`) against
Thunderbird's own OAuth code. Nothing here changes OAuth configuration (client IDs, redirect URIs, scopes, providers).

## What Thunderbird has, and what is reusable on the JVM

| Thunderbird piece | Location | JVM-usable today |
| --- | --- | --- |
| `OAuth2TokenProvider`, `OAuth2TokenProviderFactory`, `AuthStateStorage` | `mail/common` (`com.fsck.k9.mail.oauth`) | Yes. The IMAP/SMTP/POP3 stores call these for XOAUTH2 and OAUTHBEARER, so the UT app already uses the same mail-side path |
| `OAuthConfiguration`, `OAuthConfigurationProvider`, `InMemoryOAuthConfigurationProvider` | `core/common` (`net.thunderbird.core.common.oauth`) | Yes, already used |
| Wizard `AuthorizationState`, `OAuthSignInHost`, `OAuthSignInOutcome` | `feature/account/common`, `feature/account/oauth` commonMain | Yes, already used (`UtWizardOAuthHost`) |
| `RealOAuth2TokenProvider`, `AuthorizationRepository`, `AuthorizationStateRepository`, `AuthStateExtension`, `GetOAuthRequestIntent`, `OAuthLauncher.android` | `legacy/common`, `feature/account/oauth` androidMain | No. Built on AppAuth (`net.openid:appauth`): `AuthorizationService(Context)`, `AuthState`, custom tabs, Intents. It is an Android AAR; it does not run on a desktop JVM |

So the token acquisition and refresh half of Thunderbird (code exchange, refresh, `performActionWithFreshTokens`,
`AuthState` JSON as the persisted form) has no KMP or JVM counterpart to move. Making one means writing a JVM
re-implementation of AppAuth's `AuthState`, which is a rewrite, and it would change the stored format to AppAuth's
`AuthState` JSON. That is why most classes below are "keep as UT adapter", not "replace". The shared contract
(`OAuth2TokenProvider` and `AuthStateStorage`) is already what the UT engine calls.

## Class by class

Disposition: REPLACE (delete once a Thunderbird counterpart is usable), KEEP (UT adapter), MIGRATE (stored data format).

| # | UT class | Thunderbird counterpart | Disposition |
| --- | --- | --- | --- |
| 1 | `CoordinatedOAuth2TokenProvider` | `RealOAuth2TokenProvider` (implements the shared `OAuth2TokenProvider`) | KEEP. It implements the Thunderbird interface; the counterpart is AppAuth-bound. Serialises refresh per grant and fences token invalidation, which `RealOAuth2TokenProvider` does not do |
| 2 | `OAuthTokenCoordinator` | `AuthState.performActionWithFreshTokens` (inside AppAuth) | KEEP. Concurrent-refresh coalescing and write-before-return of rotated refresh tokens |
| 3 | `OAuthTokenClient` | AppAuth `AuthorizationService.performTokenRequest` | KEEP until a JVM token client exists in Thunderbird. Public-client code/PKCE and refresh over `HttpsURLConnection` |
| 4 | `OAuthTokenHttp` (`JdkOAuthTokenHttp`) | AppAuth `ConnectionBuilder` | KEEP (transport adapter) |
| 5 | `OAuthTokenStore` | `AccountAuthStateStorage` (`backend/shared`) writing `AuthState` JSON into account settings | KEEP, with a binding digest and a version byte. See migration below |
| 6 | `OAuthGrant` | none (Thunderbird keys the state by account UUID) | KEEP. Credential generation reference, needed for the keyring fence |
| 7 | `OAuthTokenScopes` | AppAuth `AuthState.scope` | KEEP (helper for the UT store format) |
| 8 | `OAuthProviderRegistry` / `OAuthProviderSpec` | `OAuthConfigurationProvider` | KEEP as composition. `wizardConfigurations()` already feeds Thunderbird's `OAuthConfigurationProvider`; the registry adds the mail-server allowlist, which Thunderbird does not have |
| 9 | `OAuthIdentityBinding` (+ `OAuthIdentityPolicy`, `OAuthIdentityRequirement`) | `RealOAuth2TokenProvider.usernames` (reads ID-token claims) | KEEP. UT deliberately never parses an unverified ID token; it binds the profile-endpoint identity to the credential |
| 10 | `OAuthIdentityCommit` | none | KEEP |
| 11 | `HttpsOAuthIdentityVerifier` | none | KEEP |
| 12 | `OAuthAccountAuthorization` (+ `...Attempt`) | `FinishOAuthSignIn` / `AuthorizationRepository` | KEEP. Orchestration is expressed through UT's attempt object |
| 13 | `OAuthAuthorizationAttempt` | AppAuth `AuthorizationRequest` (state, PKCE) | KEEP |
| 14 | `OAuthLoopbackReceiver` | none on Android (custom-tab redirect) | KEEP (UT adapter, loopback receiver) |
| 15 | `LomiriOAuthBrowser` (+ `DesktopOAuthBrowser`) | `OAuthLauncher.android` | KEEP (UT adapter, Lomiri URL dispatcher) |
| 16 | `UtWizardOAuthHost` | `OAuthSignInHost` implementation point | KEEP (UT adapter, wizard host) |
| 17 | `OAuthMailAuthentication` | `OAuth2TokenProviderFactory` wiring in `BackendsDiModule` | KEEP (composition) |
| 18 | `ManagedOAuthCredentialStore` | none | KEEP (credential backend adapter) |
| 19 | `CredentialStore` / `SecretServiceCredentialStore` | none | KEEP (credential backend adapter) |
| 20 | `ChunkedCredentialStore` | none | KEEP (credential backend adapter) |
| 21 | `SignonCredentialStore` (+ `DbusSignonClient`) | none | KEEP (credential backend adapter) |

Counts: replaced 0, kept 21, migrated 0.

Candidates that become REPLACE once Thunderbird has a JVM token client: rows 2 and 3 (and part of 1 and 4).
Doing that means either (a) extracting a platform-neutral `AuthState`-like refresh engine from Thunderbird and having
Android adopt it too (a behaviour-affecting change on a shipping path), or (b) a JVM build of AppAuth. Neither is
a wiring change, so neither was done under this brief.

## Stored tokens on a phone: nothing to sign in again

No stored format changed, so no migration runs and every existing grant keeps working:

- Token state lives in the protected keyring under `ut-oauth-v2:<account>:<generation>` as the `OAuthTokenStore`
  blob (version 2, 3 or 4; the reader accepts all three and upgrades to 4 on the next write).
- The binding digest covers account id, credential key, client ID, endpoints and scopes, not the redirect URI, so
  the per-login loopback port does not invalidate a stored refresh token.
- If a later change moves to AppAuth-style `AuthState` JSON, the migration must be: read the v2/3/4 blob, write the
  JSON through `AuthStateStorage` under a new key, verify one refresh round trip, and only then retire the old
  entry. It must be idempotent, and the old blob must stay until the new state has refreshed once.

## Constraints that held for this work

- No OAuth configuration was added or altered.
- No tokens, addresses or credentials are logged; all classes above redact in `toString`.
