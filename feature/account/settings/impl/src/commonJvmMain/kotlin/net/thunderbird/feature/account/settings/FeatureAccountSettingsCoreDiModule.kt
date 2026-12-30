package net.thunderbird.feature.account.settings

import kotlinx.collections.immutable.ImmutableList
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.feature.account.settings.impl.domain.AccountSettingsDomainContract.UseCase
import net.thunderbird.feature.account.settings.impl.domain.usecase.GetAccountName
import net.thunderbird.feature.account.settings.impl.domain.usecase.GetAccountProfile
import net.thunderbird.feature.account.settings.impl.domain.usecase.GetLegacyAccount
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateAvatarImage
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateFetchingMailSettings
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateGeneralSettings
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateReadEmailSettings
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateSearchSettings
import net.thunderbird.feature.account.settings.impl.domain.usecase.UpdateSendingMailSettings
import net.thunderbird.feature.account.settings.impl.domain.usecase.ValidateAccountName
import net.thunderbird.feature.account.settings.impl.domain.usecase.ValidateAvatarMonogram
import net.thunderbird.feature.account.settings.impl.resources.ComposeSettingsStrings
import net.thunderbird.feature.account.settings.impl.resources.SettingsStrings
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.AccountSyncIntervalSetting
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsBuilder
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsOptionsMapper
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.FetchingMailSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.MailCheckScheduleNote
import net.thunderbird.feature.account.settings.impl.ui.folders.FolderDisplaySettings
import net.thunderbird.feature.account.settings.impl.ui.folders.SpecialFolderRolesSetting
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsBuilder
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsValidator
import net.thunderbird.feature.account.settings.impl.ui.general.GeneralSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsBuilder
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.readingMail.ReadingMailSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingBuilder
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.search.SearchSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingContract
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsBuilder
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsOptionsMapper
import net.thunderbird.feature.account.settings.impl.ui.sendingMail.SendingMailSettingsViewModel
import net.thunderbird.feature.account.settings.impl.ui.syncAndNotifications.SyncAndNotificationSettingsBuilder
import net.thunderbird.feature.account.settings.impl.ui.syncAndNotifications.SyncAndNotificationSettingsContract
import net.thunderbird.feature.account.settings.impl.ui.syncAndNotifications.SyncAndNotificationSettingsViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

val featureAccountSettingsCoreDiModule = module {
    single<SettingsStrings> { ComposeSettingsStrings() }

    factory<UseCase.GetAccountName> {
        GetAccountName(
            repository = get(),
        )
    }

    factory<UseCase.UpdateReadMailSettings> {
        UpdateReadEmailSettings(
            repository = get(),
        )
    }

    factory<UseCase.UpdateFetchingMailSettings> {
        UpdateFetchingMailSettings(
            repository = get(),
        )
    }

    factory<UseCase.UpdateSendingMailSettings> {
        UpdateSendingMailSettings(
            repository = get(),
        )
    }

    factory<UseCase.UpdateSearchSettings> {
        UpdateSearchSettings(
            repository = get(),
        )
    }

    factory<UseCase.GetAccountProfile> {
        GetAccountProfile(
            repository = get(),
        )
    }

    factory<UseCase.GetLegacyAccount> {
        GetLegacyAccount(
            repository = get(),
        )
    }

    factory<UseCase.UpdateAvatarImage> {
        UpdateAvatarImage(
            repository = get(),
            mimeTypeResolver = get(),
        )
    }

    factory<UseCase.UpdateGeneralSettings> {
        UpdateGeneralSettings(
            repository = get(),
        )
    }

    factory<GeneralSettingsContract.Validator> {
        GeneralSettingsValidator(
            accountNameValidator = ValidateAccountName(),
            avatarMonogramValidator = ValidateAvatarMonogram(),
        )
    }

    factory<GeneralSettingsContract.SettingsBuilder> {
        GeneralSettingsBuilder(
            resources = get<SettingsStrings>(),
            accountColors = get<ImmutableList<Int>>(named("AccountColors")),
            monogramCreator = get(),
            validator = get(),
            featureFlagProvider = get(),
            iconCatalog = get(),
        )
    }

    viewModel { params ->
        GeneralSettingsViewModel(
            accountId = params.get(),
            getAccountName = get(),
            getAccountProfile = get(),
            updateGeneralSettings = get(),
            updateAvatarImage = get(),
            logger = get(),
        )
    }

    factory<ReadingMailSettingsContract.SettingsBuilder> {
        ReadingMailSettingsBuilder(
            resources = get<SettingsStrings>(),
        )
    }

    factory<AccountSyncIntervalSetting> {
        AccountSyncIntervalSetting(
            resources = get<SettingsStrings>(),
            optionsMapper = get<FetchingMailSettingsOptionsMapper>(),
        )
    }

    factory<SpecialFolderRolesSetting> { SpecialFolderRolesSetting(resources = get<SettingsStrings>()) }

    factory<FolderDisplaySettings> { FolderDisplaySettings(resources = get<SettingsStrings>()) }

    factory<FetchingMailSettingsOptionsMapper> {
        FetchingMailSettingsOptionsMapper(
            resources = get<SettingsStrings>(),
        )
    }

    factory<SendingMailSettingsOptionsMapper> {
        SendingMailSettingsOptionsMapper(
            resources = get<SettingsStrings>(),
        )
    }

    factory<SendingMailSettingContract.SettingsBuilder> {
        SendingMailSettingsBuilder(
            resources = get<SettingsStrings>(),
            optionMapper = get<SendingMailSettingsOptionsMapper>(),
        )
    }

    factory<FetchingMailSettingsContract.SettingsBuilder> {
        FetchingMailSettingsBuilder(
            resources = get<SettingsStrings>(),
            fetchingMailSettingsOptionsMapper = get<FetchingMailSettingsOptionsMapper>(),
            scheduleNote = getOrNull<MailCheckScheduleNote>(),
        )
    }

    factory<SearchSettingsContract.SettingsBuilder> {
        SearchSettingBuilder(
            resources = get<SettingsStrings>(),
        )
    }

    viewModel { params ->
        SyncAndNotificationSettingsViewModel(
            accountId = params.get(),
        )
    }

    factory<SyncAndNotificationSettingsContract.SettingsBuilder> {
        SyncAndNotificationSettingsBuilder(
            resources = get<SettingsStrings>(),
        )
    }

    viewModel { params ->
        ReadingMailSettingsViewModel(
            accountId = params.get(),
            getAccountName = get(),
            getLegacyAccount = get(),
            updateReadMailSettings = get(),
            resources = get(),
            logger = get(),
        )
    }

    viewModel { params ->
        FetchingMailSettingsViewModel(
            accountId = params.get(),
            logger = get(),
            getAccountName = get(),
            getLegacyAccount = get(),
            updateFetchingMailSettings = get(),
            fetchingMailSettingsOptionsMapper = get(),
        )
    }

    viewModel { params ->
        SendingMailSettingsViewModel(
            accountId = params.get(),
            logger = get<Logger>(),
            getAccountName = get(),
            getLegacyAccount = get(),
            updateSendingMailSettings = get(),
            optionsMapper = get(),
            accountCapabilities = get(),
        )
    }

    viewModel { params ->
        SearchSettingsViewModel(
            accountId = params.get(),
            getAccountName = get(),
            getLegacyAccount = get(),
            updateSearchSettings = get(),
            logger = get(),
            resources = get(),
        )
    }
}
