package net.thunderbird.feature.navigation.drawer.dropdown.ui.common

import androidx.compose.runtime.Composable
import net.thunderbird.feature.navigation.drawer.dropdown.resources.Res
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_folder_item_badge_count_greater_than_1_000
import net.thunderbird.feature.navigation.drawer.dropdown.resources.navigation_drawer_dropdown_folder_item_badge_count_greater_than_99
import org.jetbrains.compose.resources.stringResource

@Suppress("MagicNumber")
@Composable
internal fun labelForCount(
    count: Int,
) = when {
    count in 1..99 -> "$count"

    count in 100..1000 -> stringResource(
        Res.string.navigation_drawer_dropdown_folder_item_badge_count_greater_than_99,
    )

    count > 1000 -> stringResource(
        Res.string.navigation_drawer_dropdown_folder_item_badge_count_greater_than_1_000,
    )

    else -> ""
}
