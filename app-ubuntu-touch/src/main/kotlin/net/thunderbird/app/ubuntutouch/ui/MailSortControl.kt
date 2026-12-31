package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.collections.immutable.persistentListOf
import net.thunderbird.app.ubuntutouch.MailSort
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_sort_attach_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_arrival
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_attach
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_date
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_flag
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_indicator
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_sender
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_subject
import net.thunderbird.app.ubuntutouch.resources.ut_sort_by_unread
import net.thunderbird.app.ubuntutouch.resources.ut_sort_earliest_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_flagged_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_flagged_last
import net.thunderbird.app.ubuntutouch.resources.ut_sort_latest_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_sender_alpha
import net.thunderbird.app.ubuntutouch.resources.ut_sort_sender_re_alpha
import net.thunderbird.app.ubuntutouch.resources.ut_sort_subject_alpha
import net.thunderbird.app.ubuntutouch.resources.ut_sort_subject_re_alpha
import net.thunderbird.app.ubuntutouch.resources.ut_sort_unattached_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_unread_first
import net.thunderbird.app.ubuntutouch.resources.ut_sort_unread_last
import net.thunderbird.components.ui.bolt.atom.DropdownMenuBox
import net.thunderbird.components.ui.bolt.atom.button.ButtonIcon
import net.thunderbird.components.ui.bolt.atom.icon.Icons
import net.thunderbird.core.android.account.SortType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// message_list_option_menu.xml's order, which differs from SortType's declaration order (star before read/unread)
private val SORT_MENU_ORDER = persistentListOf(
    SortType.SORT_DATE,
    SortType.SORT_ARRIVAL,
    SortType.SORT_SUBJECT,
    SortType.SORT_SENDER,
    SortType.SORT_FLAGGED,
    SortType.SORT_UNREAD,
    SortType.SORT_ATTACHMENT,
)

/**
 * Thunderbird's sort menu behind the app bar's sort icon: the seven sort types in its order, the selected one marked
 * with the order in Thunderbird's own wording, and choosing the selected one again reverses it.
 */
@Composable
internal fun MailSortMenu(sort: MailSort, enabled: Boolean, onSort: (MailSort) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val marker = stringResource(Res.string.ut_sort_by_indicator)
    val labels = SortType.entries.associateWith { stringResource(it.menuLabel()) }
    val order = stringResource(sort.orderDescription())
    DropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        options = SORT_MENU_ORDER,
        onItemSelected = { type ->
            expanded = false
            onSort(sort.choose(type))
        },
        enabled = enabled,
        optionToString = { type ->
            if (type == sort.type) "$marker ${labels.getValue(type)}: $order" else labels.getValue(type)
        },
    ) {
        ButtonIcon(
            onClick = { expanded = true },
            imageVector = Icons.Outlined.Sort,
            enabled = enabled,
            contentDescription = stringResource(Res.string.ut_sort_by),
        )
    }
}

/** Thunderbird's menu choice: the selected type again reverses the order, another type keeps that type's order. */
internal fun MailSort.choose(type: SortType): MailSort = if (type == this.type) toggled() else withType(type)

private fun SortType.menuLabel(): StringResource = when (this) {
    SortType.SORT_DATE -> Res.string.ut_sort_by_date
    SortType.SORT_ARRIVAL -> Res.string.ut_sort_by_arrival
    SortType.SORT_SUBJECT -> Res.string.ut_sort_by_subject
    SortType.SORT_SENDER -> Res.string.ut_sort_by_sender
    SortType.SORT_FLAGGED -> Res.string.ut_sort_by_flag
    SortType.SORT_UNREAD -> Res.string.ut_sort_by_unread
    SortType.SORT_ATTACHMENT -> Res.string.ut_sort_by_attach
}

/** Mirrors Thunderbird's SortTypeToastProvider, which words the order after every change. */
private fun MailSort.orderDescription(): StringResource = if (ascending) {
    when (type) {
        SortType.SORT_DATE, SortType.SORT_ARRIVAL -> Res.string.ut_sort_earliest_first
        SortType.SORT_SUBJECT -> Res.string.ut_sort_subject_alpha
        SortType.SORT_SENDER -> Res.string.ut_sort_sender_alpha
        SortType.SORT_UNREAD -> Res.string.ut_sort_unread_first
        SortType.SORT_FLAGGED -> Res.string.ut_sort_flagged_first
        SortType.SORT_ATTACHMENT -> Res.string.ut_sort_attach_first
    }
} else {
    when (type) {
        SortType.SORT_DATE, SortType.SORT_ARRIVAL -> Res.string.ut_sort_latest_first
        SortType.SORT_SUBJECT -> Res.string.ut_sort_subject_re_alpha
        SortType.SORT_SENDER -> Res.string.ut_sort_sender_re_alpha
        SortType.SORT_UNREAD -> Res.string.ut_sort_unread_last
        SortType.SORT_FLAGGED -> Res.string.ut_sort_flagged_last
        SortType.SORT_ATTACHMENT -> Res.string.ut_sort_unattached_first
    }
}
