package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import org.junit.Test

class NewMailNotifierTest {
    private val posted = mutableListOf<PostalCard>()
    private val fake = PostalClient { posted += it }
    private val first = AccountIdFactory.create()
    private val second = AccountIdFactory.create()

    @Test
    fun oneCardPerAccountWithCount() {
        val notifier = PostalNewMailNotifier(fake)
        notifier.newMail(first, "Work", 3)
        notifier.newMail(second, "Home", 1)

        assertThat(posted).hasSize(2)
        assertThat(posted[0].summary).isEqualTo("3 new messages")
        assertThat(posted[0].body).isEqualTo("Work")
        assertThat(posted[0].counter).isEqualTo(3)
        assertThat(posted[1].summary).isEqualTo("1 new message")
        assertThat(posted[1].body).isEqualTo("Home")
        assertThat(posted[0].tag == posted[1].tag).isEqualTo(false)
    }

    @Test
    fun laterSyncReplacesCardForSameAccount() {
        val notifier = PostalNewMailNotifier(fake)
        notifier.newMail(first, "Work", 2)
        notifier.newMail(first, "Work", 5)
        assertThat(posted[0].tag).isEqualTo(posted[1].tag)
    }

    @Test
    fun zeroNewMessagesPostsNothing() {
        PostalNewMailNotifier(fake).newMail(first, "Work", 0)
        assertThat(posted).isEmpty()
    }

    @Test
    fun noneAppearancePostsNothing() {
        PostalNewMailNotifier(fake, { LockscreenNotificationAppearance.None }).newMail(first, "Work", 4)
        assertThat(posted).isEmpty()
    }

    @Test
    fun appNameAppearanceHidesAccountAndCount() {
        PostalNewMailNotifier(fake, { LockscreenNotificationAppearance.AppName }).newMail(first, "Work", 4)
        assertThat(posted[0].summary).isEqualTo("Mail")
        assertThat(posted[0].body).isEqualTo("")
        val payload = postalPayload(posted[0])
        assertThat(payload).doesNotContain("Work")
    }

    @Test
    fun contentAppearancesDegradeToCountOnly() {
        for (appearance in listOf(
            LockscreenNotificationAppearance.Public,
            LockscreenNotificationAppearance.SenderNames("alice@example.com"),
        )) {
            posted.clear()
            PostalNewMailNotifier(fake, { appearance }).newMail(first, "Work", 2)
            assertThat(posted[0].summary).isEqualTo("2 new messages")
            assertThat(postalPayload(posted[0])).doesNotContain("alice")
        }
    }

    @Test
    fun postFailureDoesNotPropagate() {
        PostalNewMailNotifier({ error("bus down") }).newMail(first, "Work", 1)
    }

    @Test
    fun payloadIsEscapedJsonCard() {
        val payload = postalPayload(PostalCard("t", "2 new messages", "Wo\"rk\n", 2))
        assertThat(payload).contains("\"summary\":\"2 new messages\"")
        assertThat(payload).contains("\"body\":\"Wo\\\"rk\\u000a\"")
        assertThat(payload).contains("\"emblem-counter\":{\"count\":2,\"visible\":true}")
    }

    @Test
    fun postalPathEscapesPackageName() {
        assertThat(postalPath("mail-demo.thomasredstone_mail-demo_0.1.61"))
            .isEqualTo("/com/lomiri/Postal/mail_2ddemo_2ethomasredstone")
    }

    @Test
    fun listenerCountsOnlyNewMessages() {
        val listener = ForegroundSyncListener { _, _ -> }
        listener.syncNewMessage("INBOX", "1", isOldMessage = true)
        listener.syncNewMessage("INBOX", "2", isOldMessage = false)
        listener.syncNewMessage("INBOX", "3", isOldMessage = false)
        assertThat(listener.newMessages).isEqualTo(2)
    }
}
