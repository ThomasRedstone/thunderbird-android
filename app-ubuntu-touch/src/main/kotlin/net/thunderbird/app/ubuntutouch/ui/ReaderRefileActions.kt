package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import net.thunderbird.app.ubuntutouch.RefileKind
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_many
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_no
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_one
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_title
import net.thunderbird.app.ubuntutouch.resources.ut_confirm_delete_yes
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationDialog
import net.thunderbird.feature.mail.message.list.ui.confirmation.MessageListDeleteConfirmationLabels
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderMenu
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRefileVisibility
import net.thunderbird.feature.mail.message.reader.api.domain.readerDeleteNeedsConfirmation
import net.thunderbird.feature.mail.message.reader.api.domain.readerMenu
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderPageAction
import org.jetbrains.compose.resources.stringResource

/** The reader menu for the open message of [state]: what its account and folder allow, in Thunderbird's layout. */
internal fun LiveMailState.readerMenu(
    visibility: ReaderRefileVisibility = ReaderRefileVisibility(),
    canExport: Boolean = false,
): ReaderMenu {
    val filings = canonicalFilings()
    return readerMenu(
        visibility = visibility,
        canDelete = filings.delete,
        canArchive = filings.archive,
        canMove = filings.targets.isNotEmpty(),
        canEditAsNew = content?.complete == true,
        canUnsubscribe = content?.unsubscribe != null,
        canShowHeaders = true,
        canExport = canExport,
    )
}

/** What a reader page action files, or null for the actions that are not refiles; move waits on the folder pick. */
internal fun MessageReaderPageAction.refileKind(): RefileKind? = when (this) {
    MessageReaderPageAction.DELETE -> RefileKind.DELETE
    MessageReaderPageAction.ARCHIVE -> RefileKind.ARCHIVE
    MessageReaderPageAction.MOVE -> RefileKind.MOVE
    else -> null
}

/**
 * Whether deleting the open message asks first, by Thunderbird's confirm delete and confirm delete starred settings
 * (`MessageViewFragment.onDelete`).
 */
internal fun UtMessageListSettings.readerDeleteNeedsConfirmation(starred: Boolean): Boolean =
    readerDeleteNeedsConfirmation(confirmDelete, confirmDeleteStarred, starred)

/** The shared list delete prompt, worded for the single open message. */
@Composable
internal fun ReaderDeleteConfirmation(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val one = stringResource(Res.string.ut_confirm_delete_one)
    val many = stringResource(Res.string.ut_confirm_delete_many, 1)
    MessageListDeleteConfirmationDialog(
        count = 1,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        labels = MessageListDeleteConfirmationLabels(
            title = stringResource(Res.string.ut_confirm_delete_title),
            message = { if (it == 1) one else many },
            confirm = stringResource(Res.string.ut_confirm_delete_yes),
            cancel = stringResource(Res.string.ut_confirm_delete_no),
        ),
    )
}
