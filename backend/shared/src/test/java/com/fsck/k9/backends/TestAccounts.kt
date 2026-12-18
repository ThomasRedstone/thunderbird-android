package com.fsck.k9.backends

import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.storage.profile.AvatarDto
import net.thunderbird.feature.account.storage.profile.AvatarTypeDto
import net.thunderbird.feature.account.storage.profile.ProfileDto

internal fun createTestAccount(
    accountId: AccountId,
    authenticationType: AuthType = AuthType.PLAIN,
): LegacyAccount {
    val serverSettings = ServerSettings(
        type = "imap",
        host = "imap.example.org",
        port = 993,
        connectionSecurity = ConnectionSecurity.SSL_TLS_REQUIRED,
        authenticationType = authenticationType,
        username = "username",
        password = "password",
        clientCertificateAlias = null,
    )
    return LegacyAccount(
        id = accountId,
        name = "Account",
        email = "user@example.com",
        profile = ProfileDto(
            id = accountId,
            name = "Account",
            color = -1,
            avatar = AvatarDto(
                accountId = accountId,
                avatarType = AvatarTypeDto.MONOGRAM,
                avatarMonogram = "AC",
                avatarImageUri = null,
                avatarIconName = null,
            ),
        ),
        incomingServerSettings = serverSettings,
        outgoingServerSettings = serverSettings.copy(type = "smtp", port = 587),
        identities = listOf(Identity(email = "user@example.com")),
        isSubscribedFoldersOnly = false,
        expungePolicy = Expunge.EXPUNGE_MANUALLY,
    )
}
