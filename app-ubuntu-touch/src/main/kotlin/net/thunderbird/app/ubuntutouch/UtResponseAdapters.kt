package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.Address
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.ServerSettings
import java.net.URI
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.thunderbird.app.ubuntutouch.settings.UtPrivacySettings
import net.thunderbird.core.android.account.Identity
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.privacy.PrivacySettings
import net.thunderbird.feature.account.storage.profile.AvatarDto
import net.thunderbird.feature.account.storage.profile.AvatarTypeDto
import net.thunderbird.feature.account.storage.profile.ProfileDto
import net.thunderbird.feature.mail.message.composer.response.ListPostAddresses
import net.thunderbird.feature.mail.message.composer.response.QuoteResources

// UT adapters for the shared response code. Thunderbird's logic lives in
// `:feature:mail:message:composer:response`; these only supply what Android provides there.

/** The shared code reads identities from a [LegacyAccount]; every UT account address is one of its identities. */
internal fun UtMailAccount.toLegacyAccount(
    all: List<UtMailAccount>,
    own: List<Identity>? = null,
): LegacyAccount = LegacyAccount(
    id = id,
    name = displayName,
    email = address,
    profile = ProfileDto(id, displayName, 0, AvatarDto(id, AvatarTypeDto.MONOGRAM, displayName.take(1), null, null)),
    incomingServerSettings = placeholderServer("imap", IMAP_PORT),
    outgoingServerSettings = placeholderServer("smtp", SMTP_PORT),
    identities = own?.let { it + all.filterNot { other -> other.id == id }.map(::addressIdentity) }
        ?: (listOf(this) + all.filterNot { it.id == id }).map(::addressIdentity),
)

private fun addressIdentity(account: UtMailAccount) =
    Identity(name = account.displayName, email = account.address)

/** Android parses `List-Post` with `Uri`; the desktop JVM uses `URI` and bounds what it accepts. */
internal val utListPostAddresses = ListPostAddresses { message: Message ->
    message.getHeader("List-Post").mapNotNull { header ->
        MAILTO.find(header)?.groupValues?.get(1)?.let { path ->
            runCatching { URI("mailto:$path").schemeSpecificPart }.getOrNull()
                ?.takeIf { it.length <= MAX_LIST_ADDRESS && it.none { character -> character in "\r\n" } }
                ?.let { Address.parse(it).firstOrNull { address -> '@' in address.address } }
        }
    }.toTypedArray()
}

private val MAILTO = Regex("<mailto:([^<>?\\s]+)(?:\\?[^<>]*)?>", RegexOption.IGNORE_CASE)
private const val MAX_LIST_ADDRESS = 8192

/** English strings, as UT ships no translations for the composer yet. */
internal object UtQuoteResources : QuoteResources {
    override fun messageHeaderFrom() = "From:"
    override fun messageHeaderTo() = "To:"
    override fun messageHeaderCc() = "Cc:"
    override fun messageHeaderDate() = "Sent:"
    override fun messageHeaderSubject() = "Subject:"
    override fun noSubject() = "(No subject)"
    override fun messageHeaderSeparator() = "-------- Original Message --------"
    override fun replyHeader(sender: String) = "$sender wrote:"
    override fun replyHeader(sender: String, sentDate: String) = "On $sentDate, $sender wrote:"
}

/** Fixed default settings with debug logging off; read by `QuoteDateFormatter` and the message store. */
internal class UtGeneralSettingsManager(privacy: UtPrivacySettings = UtPrivacySettings()) : GeneralSettingsManager {
    private val settings = MutableStateFlow(
        GeneralSettings(
            platformConfigProvider = UtPlatformConfig,
            privacy = PrivacySettings(isHideTimeZone = privacy.hideTimeZone, isHideUserAgent = privacy.hideUserAgent),
        ),
    )

    override fun getSettings(): GeneralSettings = settings.value
    override fun getSettingsFlow(): Flow<GeneralSettings> = settings
    override fun save(config: GeneralSettings) {
        settings.value = config
    }
    override fun getConfig(): GeneralSettings = settings.value
    override fun getConfigFlow(): Flow<GeneralSettings> = settings
}

private object UtPlatformConfig : PlatformConfigProvider {
    override val isDebug: Boolean = false
}

private const val IMAP_PORT = 993
private const val SMTP_PORT = 465

/** The shared code never connects; it only needs a well-formed account. */
private fun placeholderServer(type: String, port: Int) =
    ServerSettings(type, "invalid", port, ConnectionSecurity.SSL_TLS_REQUIRED, AuthType.PLAIN, "", null, null)
