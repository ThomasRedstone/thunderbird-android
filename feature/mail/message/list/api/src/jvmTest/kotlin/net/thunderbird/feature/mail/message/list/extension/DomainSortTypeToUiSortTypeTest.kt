package net.thunderbird.feature.mail.message.list.extension

import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlin.test.Test
import net.thunderbird.feature.mail.message.list.domain.model.SortType
import net.thunderbird.core.android.account.SortType as DomainSortType

class DomainSortTypeToUiSortTypeTest {
    @Test
    fun `every domain sort type and direction maps to its own UI sort type and back`() {
        val uiTypes = DomainSortType.entries.flatMap { type ->
            listOf(true, false).map { ascending ->
                val ui = type.toSortType(ascending)
                assertThat(ui.toDomainSortType()).isEqualTo(type to ascending)
                ui
            }
        }
        assertThat(uiTypes.toSet().size).isEqualTo(SortType.entries.size)
    }

    @Test
    fun `date ascending is the earliest first order`() {
        assertThat(DomainSortType.SORT_DATE.toSortType(isAscending = true)).isEqualTo(SortType.DateAsc)
        assertThat(SortType.UnreadDesc.toDomainSortType()).isEqualTo(DomainSortType.SORT_UNREAD to false)
    }
}
