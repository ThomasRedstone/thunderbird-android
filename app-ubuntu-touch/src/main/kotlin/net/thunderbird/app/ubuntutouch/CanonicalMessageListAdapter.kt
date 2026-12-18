package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.graphics.Color
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.message.list.domain.model.SortCriteria
import net.thunderbird.feature.mail.message.list.domain.model.SortType
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.ui.format.formatMessageListDate
import net.thunderbird.feature.mail.message.list.ui.state.Account
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressStyle
import net.thunderbird.feature.mail.message.list.ui.state.ComposedAddressUi
import net.thunderbird.feature.mail.message.list.ui.state.Folder
import net.thunderbird.feature.mail.message.list.ui.state.MessageItemUi
import net.thunderbird.feature.mail.message.list.ui.state.MessageListFooter
import net.thunderbird.feature.mail.message.list.ui.state.MessageListMetadata
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import net.thunderbird.feature.mail.message.list.ui.state.PaginationUi

/**
 * Projects the existing protected cache's current folder into the canonical mobile list model, applying the
 * user's message list [options].
 */
internal fun LiveMailState.canonicalMessageList(
    options: UtMessageListSettings = UtMessageListSettings(),
): MessageListState.LoadedMessages? {
    val context = account?.let { owner -> folder?.let { owner to it } }
    if (context == null || content != null || searchAllFolders) return null
    val (accountId, mailFolder) = context
    val owner = Account(accountId, Color.Unspecified)
    val selected = selection.keys
    val items = messages.map { summary ->
        MessageItemUi(
            state = if (summary.unread) MessageItemUi.State.Unread else MessageItemUi.State.Read,
            id = summary.id,
            messageReference = summary.id,
            account = owner,
            senders = ComposedAddressUi(
                displayName = summary.sender,
                displayNameStyles = if (summary.unread) {
                    ComposedAddressStyle.AllBold
                } else {
                    persistentListOf(ComposedAddressStyle.Regular(0))
                },
            ),
            subject = summary.subject,
            excerpt = "",
            formattedReceivedAt = summary.effectiveDate?.let {
                formatMessageListDate(it, options.dateTimeFormat)
            }.orEmpty(),
            hasAttachments = false,
            starred = summary.starred,
            encrypted = false,
            answered = false,
            forwarded = false,
            selected = MailMessageKey(accountId, mailFolder.id, summary.id) in selected,
        )
    }.toImmutableList()
    val criteria = SortCriteria(
        sort.toCanonicalSortType(),
        if (sort in setOf(MailSort.NEWEST, MailSort.OLDEST)) null else SortType.DateDesc,
    )
    return MessageListState.LoadedMessages(
        metadata = MessageListMetadata(
            folder = Folder(mailFolder.id, owner, mailFolder.name, FolderType.REGULAR),
            swipeActions = persistentMapOf(
                accountId to utSwipeActions(
                    accountId,
                    filings = swipeFilings(mailFolder.id),
                ),
            ),
            sortCriteriaPerAccount = persistentMapOf(accountId to criteria),
            isActive = true,
            footer = MessageListFooter(showFooter = false),
            paging = PaginationUi(endReached = true),
        ),
        preferences = options.toPreferences(),
        messages = items,
    )
}

private fun UtMessageListSettings.toPreferences() = MessageListPreferences(
    density = density,
    groupConversations = false,
    showCorrespondentNames = true,
    showMessageAvatar = false,
    showFavouriteButton = showStars,
    senderAboveSubject = senderAboveSubject,
    excerptLines = 0,
    dateTimeFormat = dateTimeFormat,
)

private fun MailSort.toCanonicalSortType(): SortType = when (this) {
    MailSort.NEWEST -> SortType.DateDesc
    MailSort.OLDEST -> SortType.DateAsc
    MailSort.SUBJECT -> SortType.SubjectAsc
    MailSort.SENDER -> SortType.SenderAsc
    MailSort.UNREAD -> SortType.UnreadDesc
    MailSort.STARRED -> SortType.FlaggedDesc
}

/** Filings the open folder allows: not into the folder you are in, and delete only where Trash exists. */
private fun LiveMailState.swipeFilings(openFolder: String) = UtSwipeFilings(
    archive = archiveFolder != null && archiveFolder != openFolder,
    delete = trashFolder != null && trashFolder != openFolder,
    move = folders.any { it.id != openFolder },
)
