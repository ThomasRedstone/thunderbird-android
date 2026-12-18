package net.thunderbird.app.ubuntutouch.settings

import androidx.compose.ui.graphics.vector.ImageVector
import com.eygraber.uri.Uri
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.MailFolderRoleStore
import net.thunderbird.app.ubuntutouch.mailDatabasePath
import net.thunderbird.core.android.account.LegacyAccountRepository
import net.thunderbird.core.file.MimeType
import net.thunderbird.core.file.MimeTypeResolver
import net.thunderbird.core.preference.display.inboxSettings.DisplayInboxSettingsPreferenceManager
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.core.preference.interaction.InteractionSettingsPreferenceManager
import net.thunderbird.core.preference.notification.NotificationPreferenceManager
import net.thunderbird.core.ui.setting.SettingViewProvider
import net.thunderbird.core.ui.setting.dialog.DialogSettingViewProvider
import net.thunderbird.feature.account.AccountCapabilities
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.avatar.AvatarIcon
import net.thunderbird.feature.account.avatar.AvatarIconCatalog
import net.thunderbird.feature.account.avatar.AvatarImageRepository
import net.thunderbird.feature.account.avatar.AvatarMonogramCreator
import net.thunderbird.feature.account.avatar.DefaultAvatarIconCatalog
import net.thunderbird.feature.account.avatar.DefaultAvatarMonogramCreator
import net.thunderbird.feature.account.profile.AccountProfileRepository
import net.thunderbird.feature.account.settings.featureAccountSettingsCoreDiModule
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** Binds the shared account settings feature to Ubuntu Touch storage. */
internal val utSettingsDiModule = module {
    includes(featureAccountSettingsCoreDiModule)

    single { UtGeneralPreferences(mailDatabasePath().resolveSibling("general-settings")) }
    single<MessageListPreferencesManager> { UtMessageListPreferencesManager(get()) }
    single<DisplayInboxSettingsPreferenceManager> { UtDisplayInboxSettingsPreferenceManager(get()) }
    single<InteractionSettingsPreferenceManager> { UtInteractionSettingsPreferenceManager(get()) }
    single<NotificationPreferenceManager> { UtNotificationPreferenceManager(get()) }
    single { UtAccountSyncSettings(get()) }
    single { UtAccountNotificationSettings(get()) }
    single { UtAccountLegacySettings(get(), get()) }
    single<LegacyAccountRepository> { UtLegacyAccountRepository(get(), get()) }
    single<AccountCapabilities> { UtAccountCapabilities() }
    single { UtFolderSettings(get(), MailFolderRoleStore(get(), get()), get(), get()) }
    single<AccountProfileRepository> { UtAccountProfileRepository(get(), get(), get()) }
    single<AvatarMonogramCreator> { DefaultAvatarMonogramCreator() }
    single<AvatarIconCatalog<AvatarIcon<ImageVector>>> { DefaultAvatarIconCatalog() }
    single<SettingViewProvider> { DialogSettingViewProvider() }
    factory<ImmutableList<Int>>(named("AccountColors")) { UT_ACCOUNT_COLORS.toImmutableList() }

    // Avatar images need a file picker, which the client does not have yet. Uploads are refused and the picker
    // request is ignored, so only monogram and icon avatars are usable.
    single<AvatarImageRepository> { UnavailableAvatarImageRepository }
    single<MimeTypeResolver> { NoMimeTypeResolver }
}

private object UnavailableAvatarImageRepository : AvatarImageRepository {
    override suspend fun update(id: AccountId, imageUri: Uri): Uri =
        throw UnsupportedOperationException("Avatar images are not available on Ubuntu Touch yet")

    override suspend fun delete(id: AccountId) = Unit
}

private object NoMimeTypeResolver : MimeTypeResolver {
    override fun getMimeType(uri: Uri): MimeType? = null
}
