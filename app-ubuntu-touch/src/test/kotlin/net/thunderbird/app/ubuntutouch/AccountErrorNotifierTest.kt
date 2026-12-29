package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import org.junit.Test

class AccountErrorNotifierTest {
    private val account = AccountIdFactory.create()
    private val posted = mutableListOf<PostalCard>()
    private val cleared = mutableListOf<String>()
    private val postal = object : PostalClient {
        override fun post(card: PostalCard) {
            posted += card
        }

        override fun clear(tags: List<String>) {
            cleared += tags
        }

        override fun setCounter(count: Int) = error("error cards must not touch the emblem")
    }

    private fun notifier(
        appearance: LockscreenNotificationAppearance = LockscreenNotificationAppearance.Public,
        name: String? = "Work",
    ) = PostalAccountErrorNotifier(postal, { name }, { appearance })

    @Test
    fun authenticationErrorUsesThunderbirdText() {
        notifier().authenticationError(account, incoming = true)

        assertThat(posted).hasSize(1)
        assertThat(posted[0].summary).isEqualTo("Authentication failed")
        assertThat(posted[0].body).contains("Work")
        assertThat(posted[0].counter).isNull()
    }

    @Test
    fun certificateErrorNamesTheAccountInTheTitle() {
        notifier().certificateError(account, incoming = false)

        assertThat(posted[0].summary).isEqualTo("Certificate error for Work")
        assertThat(posted[0].body).isEqualTo("Check your server settings")
    }

    @Test
    fun sendFailedShowsTitleOnlyNeverTheCause() {
        notifier().sendFailed(account)

        assertThat(posted[0].summary).isEqualTo("Failed to send some messages")
        assertThat(posted[0].body).isEqualTo("")
    }

    @Test
    fun defaultAppearanceUsesTheLockScreenForm() {
        val hidden = notifier(LockscreenNotificationAppearance.MessageCount)
        hidden.authenticationError(account, incoming = true)
        hidden.certificateError(account, incoming = true)

        assertThat(posted[0].body).isEqualTo("")
        assertThat(posted[1].body).isEqualTo("Certificate error")
    }

    @Test
    fun noneAppearancePostsNothing() {
        val silent = notifier(LockscreenNotificationAppearance.None)
        silent.authenticationError(account, incoming = true)
        silent.certificateError(account, incoming = true)
        silent.sendFailed(account)

        assertThat(posted).isEmpty()
    }

    @Test
    fun unknownAccountPostsNothing() {
        notifier(name = null).authenticationError(account, incoming = true)
        assertThat(posted).isEmpty()
    }

    @Test
    fun eachKindAndSideHasItsOwnTagAndClearsOnlyThatOne() {
        val notifier = notifier()
        notifier.authenticationError(account, incoming = true)
        notifier.authenticationError(account, incoming = false)
        notifier.certificateError(account, incoming = true)
        notifier.sendFailed(account)
        assertThat(posted.map { it.tag }.toSet()).hasSize(4)

        notifier.clearAuthenticationError(account, incoming = true)
        notifier.clearCertificateError(account, incoming = true)
        notifier.clearSendFailed(account)

        assertThat(cleared).isEqualTo(
            listOf(posted[0].tag, posted[2].tag, posted[3].tag),
        )
        assertThat(cleared).doesNotContain(posted[1].tag)
    }

    @Test
    fun repeatReplacesTheEarlierCard() {
        val notifier = notifier()
        notifier.sendFailed(account)
        notifier.sendFailed(account)
        assertThat(posted[0].tag).isEqualTo(posted[1].tag)
    }

    @Test
    fun payloadWithoutCounterHasNoEmblem() {
        val payload = postalPayload(PostalCard("t", "Authentication failed", "Work"))
        assertThat(payload).doesNotContain("emblem")
        assertThat(payload).contains("\"summary\":\"Authentication failed\"")
    }

    @Test
    fun brokenPostalNeverFailsTheCaller() {
        val broken = PostalAccountErrorNotifier({ error("bus down") }, { "Work" })
        broken.sendFailed(account)
        broken.clearSendFailed(account)
    }

    @Test
    fun syncNotifierForwardsToTheErrorNotifier() {
        val sync = UtSyncNotifier(notifier())
        sync.showAuthenticationErrorNotification(account, incoming = true)
        sync.showCertificateErrorNotification(account, incoming = true)
        sync.showSendFailedNotification(account, Exception("550 someone@example.org rejected"))
        sync.clearAuthenticationErrorNotification(account, incoming = true)
        sync.clearCertificateErrorNotifications(account, incoming = true)
        sync.clearSendFailedNotification(account)

        assertThat(posted).hasSize(3)
        assertThat(cleared).hasSize(3)
        assertThat(posted.joinToString { it.summary + it.body }).doesNotContain("someone@example.org")
    }

    @Test
    fun sendFailureOpensTheOutbox() {
        notifier().sendFailed(account)
        assertThat(posted.single().actions).isEqualTo(listOf("mail-demo://outbox/$account"))
    }

    @Test
    fun authenticationAndCertificateFailuresOpenTheServerSettingsOfTheSideThatFailed() {
        val notifier = notifier()
        notifier.authenticationError(account, incoming = true)
        notifier.authenticationError(account, incoming = false)
        notifier.certificateError(account, incoming = true)
        notifier.certificateError(account, incoming = false)
        assertThat(posted.map { it.actions }).isEqualTo(
            listOf(
                listOf("mail-demo://settings/$account/incoming"),
                listOf("mail-demo://settings/$account/outgoing"),
                listOf("mail-demo://settings/$account/incoming"),
                listOf("mail-demo://settings/$account/outgoing"),
            ),
        )
    }
}
