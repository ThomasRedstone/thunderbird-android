package net.thunderbird.core.common.contact

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import kotlin.test.Test

class ContactSuggestionRankingTest {
    private fun c(name: String?, email: String, starred: Boolean = false, times: Int = 0, key: String? = name) =
        ContactSuggestion(name, email, starred, times, key)

    @Test
    fun `starred then most contacted then sort key`() {
        val result = rankContactSuggestions(
            listOf(
                c("Bob Z", "bz@x.org"),
                c("Bob A", "ba@x.org"),
                c("Bob Often", "bo@x.org", times = 5),
                c("Bob Star", "bs@x.org", starred = true),
            ),
            "bob",
        )
        assertThat(result.map { it.emailAddress }).containsExactly("bs@x.org", "bo@x.org", "ba@x.org", "bz@x.org")
    }

    @Test
    fun `matches name or address ignoring case`() {
        val result =
            rankContactSuggestions(listOf(c("Alice", "a@x.org"), c(null, "ALICIA@x.org"), c("Zed", "z@x.org")), "ali")
        assertThat(result.map { it.emailAddress }).containsExactly("a@x.org", "ALICIA@x.org")
    }

    @Test
    fun `drops duplicates and non ascii addresses`() {
        val result =
            rankContactSuggestions(listOf(c("Al", "a@x.org"), c("Al Two", "A@x.org"), c("Al", "ä@x.org")), "al")
        assertThat(result.map { it.name }).containsExactly("Al")
    }

    @Test
    fun `blank query and zero limit give nothing`() {
        assertThat(rankContactSuggestions(listOf(c("Al", "a@x.org")), "  ")).isEmpty()
        assertThat(rankContactSuggestions(listOf(c("Al", "a@x.org")), "a", limit = 0)).isEmpty()
    }

    @Test
    fun `missing sort key sorts last`() {
        val result =
            rankContactSuggestions(listOf(c("Al", "a@x.org", key = null), c("Al B", "b@x.org", key = "al b")), "al")
        assertThat(result.map { it.emailAddress }).containsExactly("b@x.org", "a@x.org")
    }
}
