package net.thunderbird.feature.mail.message.list.internal.domain.usecase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import net.thunderbird.core.preference.display.DisplaySettingsPreferenceManager
import net.thunderbird.core.preference.interaction.InteractionSettingsPreferenceManager
import net.thunderbird.feature.mail.message.list.domain.DomainContract
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.preferences.actionsRequiringUserConfirmation

class GetMessageListPreferences(
    private val displayPreferenceManager: DisplaySettingsPreferenceManager,
    private val interactionPreferenceManager: InteractionSettingsPreferenceManager,
) : DomainContract.UseCase.GetMessageListPreferences {
    override fun invoke(): Flow<MessageListPreferences> = displayPreferenceManager
        .getConfigFlow()
        .combine(interactionPreferenceManager.getConfigFlow()) { displaySettings, interactionSettings ->
            val inboxSettings = displaySettings.inboxSettings
            val messageListSettings = displaySettings.visualSettings.messageListSettings

            MessageListPreferences(
                density = messageListSettings.uiDensity,
                groupConversations = inboxSettings.isThreadedViewEnabled,
                showCorrespondentNames = messageListSettings.isShowCorrespondentNames,
                showMessageAvatar = messageListSettings.isShowContactPicture,
                showFavouriteButton = inboxSettings.isShowMessageListStars,
                senderAboveSubject = inboxSettings.isMessageListSenderAboveSubject,
                excerptLines = messageListSettings.previewLines,
                dateTimeFormat = messageListSettings.dateTimeFormat,
                actionRequiringUserConfirmation = interactionSettings.actionsRequiringUserConfirmation(),
                colorizeBackgroundWhenRead = messageListSettings.isUseBackgroundAsUnreadIndicator,
            )
        }
}
