package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.core.android.account.SortType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Thunderbird's sort menu: the seven sort types in its order, the selected one marked, and choosing the selected
 * one again reverses it. The closed control states the current order in Thunderbird's own wording.
 */
@Composable
internal fun MailSortControl(sort: MailSort, enabled: Boolean, onSort: (MailSort) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        ButtonText(
            "${stringResource(Res.string.ut_sort_by)} ${stringResource(sort.type.menuLabel())}: " +
                stringResource(sort.orderDescription()),
            { open = !open },
            enabled = enabled,
        )
        if (open) {
            SortType.entries.forEach { type ->
                val marker = if (type == sort.type) stringResource(Res.string.ut_sort_by_indicator) + " " else ""
                ButtonText(
                    marker + stringResource(type.menuLabel()),
                    {
                        open = false
                        onSort(if (type == sort.type) sort.toggled() else sort.withType(type))
                    },
                    enabled = enabled,
                    modifier = Modifier.testTag("sort-${type.name}"),
                )
            }
        }
    }
}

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
