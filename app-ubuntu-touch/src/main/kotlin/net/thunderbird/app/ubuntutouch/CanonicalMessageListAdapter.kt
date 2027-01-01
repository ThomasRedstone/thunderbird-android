package net.thunderbird.app.ubuntutouch

import androidx.compose.ui.graphics.Color
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_load_more_messages
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.settings.toInteractionSettings
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.feature.mail.folder.FolderType
import net.thunderbird.feature.mail.message.list.domain.model.SortCriteria
import net.thunderbird.feature.mail.message.list.extension.toSortType
import net.thunderbird.feature.mail.message.list.preferences.MessageListItemStyle
import net.thunderbird.feature.mail.message.list.preferences.MessageListPreferences
import net.thunderbird.feature.mail.message.list.preferences.actionsRequiringUserConfirmation
import net.thunderbird.feature.mail.message.list.ui.confirmation.canReportSpam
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
import net.thunderbird.feature.mail.message.list.ui.threading.groupedByThread
import net.thunderbird.feature.mail.message.list.ui.threading.threadRow
import org.jetbrains.compose.resources.getString
import net.thunderbird.core.android.account.SortType as DomainSortType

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
    val rows = messages.map { summary ->
        summary to MessageItemUi(
            state = if (summary.unread) MessageItemUi.State.Unread else MessageItemUi.State.Read,
            id = summary.id,
            messageReference = summary.id,
            account = owner,
            senders = summary.senders(options),
            subject = summary.subject,
            excerpt = summary.preview,
            formattedReceivedAt = summary.effectiveDate?.let {
                formatMessageListDate(it, options.dateTimeFormat)
            }.orEmpty(),
            hasAttachments = summary.hasAttachments,
            starred = summary.starred,
            encrypted = false,
            answered = false,
            forwarded = false,
            selected = MailMessageKey(accountId, mailFolder.id, summary.id) in selected,
        )
    }
    val items = rows.visibleRows(options.groupConversations, thread).toImmutableList()
    val criteria = sort.toCanonicalCriteria()
    return MessageListState.LoadedMessages(
        metadata = MessageListMetadata(
            folder = Folder(mailFolder.id, owner, mailFolder.displayName, FolderType.REGULAR),
            swipeActions = persistentMapOf(
                accountId to utSwipeActions(
                    accountId,
                    defaults = options.swipeActions,
                    filings = swipeFilings(mailFolder.id),
                ),
            ),
            sortCriteriaPerAccount = persistentMapOf(accountId to criteria),
            isActive = true,
            footer = if (moreMessages) {
                // Thunderbird's list footer: a click loads more of the folder (MessagingController.loadMoreMessages).
                MessageListFooter(showFooter = true, text = runBlocking { getString(Res.string.ut_load_more_messages) })
            } else {
                MessageListFooter(showFooter = false)
            },
            paging = PaginationUi(endReached = true),
        ),
        preferences = options.toPreferences(),
        messages = items,
    )
}

private fun UtMessageListSettings.toPreferences() = MessageListPreferences(
    density = density,
    groupConversations = groupConversations,
    showCorrespondentNames = showCorrespondentNames,
    showMessageAvatar = showContactPictures,
    showFavouriteButton = showStars,
    senderAboveSubject = senderAboveSubject,
    excerptLines = previewLines,
    dateTimeFormat = dateTimeFormat,
    actionRequiringUserConfirmation = toInteractionSettings().actionsRequiringUserConfirmation(),
    colorizeBackgroundWhenRead = backgroundAsUnreadIndicator,
    // The released Android app draws the list with its View row, which ClassicMessageItem ports
    itemStyle = MessageListItemStyle.Classic,
)

/**
 * The rows to list. Opening a thread lists that conversation's messages as they are; otherwise, with grouping on,
 * each conversation of the folder is one row of its newest message carrying the thread count (see [threadRow]).
 * Messages Thunderbird has not threaded stay single rows.
 */
private fun List<Pair<MailSummary, MessageItemUi>>.visibleRows(grouped: Boolean, thread: Long?): List<MessageItemUi> =
    when {
        thread != null -> filter { (summary, _) -> summary.threadRoot == thread }.map { it.second }

        !grouped -> map { it.second }

        else -> groupedByThread(
            threadOf = { (summary, _) -> summary.threadRoot },
            isNewer = { (candidate, _), (current, _) ->
                (candidate.effectiveDate ?: Long.MIN_VALUE) > (current.effectiveDate ?: Long.MIN_VALUE)
            },
        ).map { group -> threadRow(group.representative.second, group.members.map { it.second }) }
    }

/** Thunderbird's own mapping: the primary type and direction, then the date direction as the secondary. */
private fun MailSort.toCanonicalCriteria(): SortCriteria {
    val primary = type.toSortType(ascending)
    val secondary = DomainSortType.SORT_DATE.toSortType(dateAscending)
        .takeIf { primary !in SortCriteria.SecondaryNotRequiredForSortTypes }
    return SortCriteria(primary, secondary)
}

/** Filings the open folder allows: not into the folder you are in, and delete only where Trash exists. */
private fun LiveMailState.swipeFilings(openFolder: String) = UtSwipeFilings(
    archive = archiveFolder != null && archiveFolder != openFolder,
    delete = trashFolder != null && trashFolder != openFolder,
    spam = canReportSpam(openFolder, spamFolder) && spamFolder !in moveBlocked,
    move = folders.any { it.id != openFolder },
)

/** Thunderbird lists a single sender by its name, or by its address when it gave none; several stay joined. */
private val MailSummary.listedSender: String get() = senderPersonal ?: sender

private fun MailSummary.senders(options: UtMessageListSettings) = ComposedAddressUi(
    displayName = options.senderDisplayName(
        if (options.showCorrespondentNames) listedSender else senderAddress.ifEmpty { sender },
        senderAddress,
    ),
    avatar = options.senderAvatar(listedSender, senderAddress),
    color = senderAddress.takeIf { it.isNotEmpty() && ',' !in it }?.let { unknownContactColor(it, senderPersonal) },
    displayNameStyles = if (unread) {
        ComposedAddressStyle.AllBold
    } else {
        persistentListOf(ComposedAddressStyle.Regular(0))
    },
)
