package net.thunderbird.feature.navigation.drawer.dropdown

import androidx.compose.runtime.Stable
import net.thunderbird.feature.account.AccountId

@Stable
data class FolderDrawerState(
    val selectedAccountId: AccountId? = null,
    val selectedFolderId: String? = null,
)
