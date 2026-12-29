package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class AppLinksTest {
    private val account = AccountIdFactory.create()

    @Test
    fun `each notification link survives the url round trip`() {
        listOf(
            AppLink.Inbox(account),
            AppLink.Outbox(account),
            AppLink.ServerSettings(account, outgoing = false),
            AppLink.ServerSettings(account, outgoing = true),
        ).forEach { link -> assertThat(parseAppLink(checkNotNull(link.toUrl()))).isEqualTo(link) }
    }

    @Test
    fun `urls look the way the packaging registers them`() {
        assertThat(AppLink.Inbox(account).toUrl()).isEqualTo("mail-demo://inbox/$account")
        assertThat(AppLink.ServerSettings(account, true).toUrl()).isEqualTo("mail-demo://settings/$account/outgoing")
        assertThat(AppLink.Compose(ResponseSeed()).toUrl()).isNull()
    }

    @Test
    fun `malformed and foreign links are refused`() {
        listOf(
            "",
            "https://example.test/",
            "mail-demo://inbox",
            "mail-demo://inbox/not-an-account",
            "mail-demo://inbox/$account/extra",
            "mail-demo://inbox/$account?x=1",
            "mail-demo://inbox/$account#x",
            "mail-demo://settings/$account",
            "mail-demo://settings/$account/sideways",
            "mail-demo://nowhere/$account",
            "mail demo://inbox/$account",
        ).forEach { assertThat(parseAppLink(it)).isNull() }
    }

    @Test
    fun `a mailto link becomes a new message`() {
        val action = checkNotNull(parseAppLink("mailto:a@example.test?subject=Hi")).toAction()
        assertThat(action).isEqualTo(LinkAction.NewMessage(ResponseSeed(to = "a@example.test", subject = "Hi")))
    }

    @Test
    fun `each kind of notification goes where the task says`() {
        assertThat(AppLink.Inbox(account).toAction()).isEqualTo(LinkAction.ShowInbox(account))
        assertThat(AppLink.Outbox(account).toAction()).isEqualTo(LinkAction.ShowOutbox(account))
        assertThat(AppLink.ServerSettings(account, true).toAction())
            .isEqualTo(LinkAction.ShowServerSettings(account, outgoing = true))
    }

    @Test
    fun `the inbox keeps ours in order, drops the rest and empties when taken`() {
        val inbox = AppLinkInbox()
        inbox.offer(listOf("--flag", "mailto:a@example.test", "https://example.test", "mail-demo://outbox/$account"))
        val taken = inbox.take()
        assertThat(taken.map { it::class }).containsExactly(AppLink.Compose::class, AppLink.Outbox::class)
        assertThat(inbox.take()).isEmpty()
    }

    @Test
    fun `the inbox is bounded`() {
        val inbox = AppLinkInbox()
        repeat(50) { inbox.offer(listOf("mail-demo://inbox/$account")) }
        assertThat(inbox.take().size).isEqualTo(10)
    }
}
