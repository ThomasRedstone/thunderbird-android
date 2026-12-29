package net.thunderbird.app.ubuntutouch

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.FolderType
import java.nio.file.Files
import net.thunderbird.app.ubuntutouch.settings.UtAccountNotificationSettings
import net.thunderbird.app.ubuntutouch.settings.UtQuietTime
import net.thunderbird.app.ubuntutouch.settings.suppressesAt
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.notification.api.LockscreenNotificationAppearance
import org.junit.Test

@OptIn(kotlin.time.ExperimentalTime::class)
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
    fun defaultHidesSenderAndSubject() {
        PostalNewMailNotifier(fake).newMail(first, "Work", 2)
        assertThat(posted[0].summary).isEqualTo("2 new messages")
        assertThat(posted[0].body).isEqualTo("Work")
    }

    @Test
    fun settingMapsToThunderbirdAppearance() {
        assertThat(LockScreenNotificationVisibility.MESSAGE_COUNT.toAppearance())
            .isEqualTo(LockscreenNotificationAppearance.MessageCount)
        assertThat(LockScreenNotificationVisibility.NOTHING.toAppearance())
            .isEqualTo(LockscreenNotificationAppearance.None)
        assertThat(LockScreenNotificationVisibility.APP_NAME.toAppearance())
            .isEqualTo(LockscreenNotificationAppearance.AppName)
        var setting = LockScreenNotificationVisibility.NOTHING
        val notifier = PostalNewMailNotifier(fake, { setting.toAppearance() })
        notifier.newMail(first, "Work", 1)
        assertThat(posted).isEmpty()
        setting = LockScreenNotificationVisibility.MESSAGE_COUNT
        notifier.newMail(first, "Work", 1)
        assertThat(posted).hasSize(1)
    }

    @Test
    fun clearRemovesCardAndRecomputesEmblem() {
        val cleared = mutableListOf<List<String>>()
        val counters = mutableListOf<Int>()
        val client = object : PostalClient {
            override fun post(card: PostalCard) {
                posted += card
            }

            override fun clear(tags: List<String>) {
                cleared += tags
            }

            override fun setCounter(count: Int) {
                counters += count
            }
        }
        val notifier = PostalNewMailNotifier(client)
        notifier.newMail(first, "Work", 3)
        notifier.newMail(second, "Home", 1)
        assertThat(posted[1].counter).isEqualTo(4)
        notifier.clear(first)
        assertThat(cleared).isEqualTo(listOf(listOf(posted[0].tag)))
        assertThat(counters).isEqualTo(listOf(1))
        notifier.clear(second)
        assertThat(counters).isEqualTo(listOf(1, 0))
    }

    @Test
    fun clearFailureDoesNotPropagate() {
        val client = object : PostalClient {
            override fun post(card: PostalCard) = Unit
            override fun clear(tags: List<String>) = error("bus down")
        }
        PostalNewMailNotifier(client).clear(first)
    }

    @Test
    fun listenerCountsOnlyNewMessages() {
        val listener = ForegroundSyncListener { _, _ -> }
        listener.syncNewMessage("INBOX", "1", isOldMessage = true)
        listener.syncNewMessage("INBOX", "2", isOldMessage = false)
        listener.syncNewMessage("INBOX", "3", isOldMessage = false)
        assertThat(listener.newMessages).isEqualTo(2)
    }

    @Test
    fun emblemTotalSurvivesARestart() {
        val counts = NotifiedCounts.inMemory()
        PostalNewMailNotifier(fake, counts = counts).newMail(first, "Work", 3)

        // A new process: a fresh notifier over the same stored counts.
        val restarted = PostalNewMailNotifier(fake, counts = counts)
        restarted.newMail(second, "Home", 1)
        assertThat(posted.last().counter).isEqualTo(4)
    }

    @Test
    fun clearingAfterARestartRecomputesFromStoredCounts() {
        val counts = NotifiedCounts.inMemory()
        PostalNewMailNotifier(fake, counts = counts).apply {
            newMail(first, "Work", 3)
            newMail(second, "Home", 2)
        }
        val counters = mutableListOf<Int>()
        val client = object : PostalClient {
            override fun post(card: PostalCard) = Unit
            override fun setCounter(count: Int) {
                counters += count
            }
        }
        val restarted = PostalNewMailNotifier(client, counts = counts)
        restarted.clear(first)
        assertThat(counters).isEqualTo(listOf(2))
        assertThat(counts.load().size).isEqualTo(1)
    }

    @Test
    fun brokenCountStoreDoesNotStopNotifying() {
        val broken = object : NotifiedCounts {
            override fun load(): Map<String, Int> = error("db down")
            override fun set(account: String, count: Int) = error("db down")
            override fun remove(account: String) = error("db down")
        }
        val notifier = PostalNewMailNotifier(fake, counts = broken)
        notifier.newMail(first, "Work", 2)
        assertThat(posted.single().counter).isEqualTo(2)
        notifier.clear(first)
    }

    @Test
    fun accountWithNotificationsOffPostsNothingAndLeavesEmblem() {
        val notifier = PostalNewMailNotifier(fake, enabled = { it == second })
        notifier.newMail(first, "Work", 5)
        assertThat(posted).isEmpty()
        notifier.newMail(second, "Home", 1)
        assertThat(posted.single().counter).isEqualTo(1)
    }

    @Test
    fun storedCountsAndAccountSwitchSurviveReopeningTheDatabase() {
        val path = Files.createTempDirectory("notify-settings").resolve("mail.sqlite")
        try {
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.isEnabled(first)).isTrue()
                settings.setEnabled(first, false)
                settings.set(first.toString(), 3)
                settings.set(second.toString(), 1)
                settings.set(first.toString(), 4)
                settings.remove(second.toString())
            }
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.isEnabled(first)).isFalse()
                assertThat(settings.isEnabled(second)).isTrue()
                assertThat(settings.load()).isEqualTo(mapOf(first.toString() to 4))
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-wal"))
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-shm"))
            Files.deleteIfExists(path.parent)
        }
    }

    @get:org.junit.Rule val storeFolder = org.junit.rules.TemporaryFolder()
    private val storeRoot by lazy { storeFolder.newFolder("stores").toPath() }
    private val stores by lazy {
        UtMessageStoreProvider(
            storeRoot,
            net.thunderbird.components.core.logging.DefaultLogger(
                object : net.thunderbird.components.core.logging.LogSink {
                    override val level = net.thunderbird.components.core.logging.LogLevel.VERBOSE
                    override fun log(event: net.thunderbird.components.core.logging.LogEvent) = Unit
                },
            ),
        )
    }

    /** Thunderbird's own backend storage over a real store, as the sync engine writes through it. */
    private fun storageWithInbox(validity: Long?): com.fsck.k9.backend.api.BackendStorage = emptyStorage().also {
        it.createFolderUpdater().use { updater ->
            updater.createFolders(listOf(com.fsck.k9.backend.api.FolderInfo("INBOX", "INBOX", FolderType.INBOX)))
        }
        validity?.let { v -> it.getFolder("INBOX").setFolderExtraNumber("imapUidValidity", v) }
    }

    private fun emptyStorage() = stores.backendStorage(AccountIdFactory.create())

    @Test
    fun baselineIsKeptWhileUidValidityIsUnchanged() {
        val storage = storageWithInbox(7)
        val baseline = StoredFolderBaseline(storage)
        assertThat(baseline.isEstablished("INBOX")).isFalse()
        baseline.establish("INBOX")
        assertThat(baseline.isEstablished("INBOX")).isTrue()
        assertThat(baseline.isCurrent("INBOX")).isTrue()
    }

    @Test
    fun baselineIsStaleWhenTheServerRebuildsTheFolder() {
        val storage = storageWithInbox(7)
        val baseline = StoredFolderBaseline(storage)
        baseline.establish("INBOX")

        storage.getFolder("INBOX").setFolderExtraNumber("imapUidValidity", 8)
        assertThat(baseline.isCurrent("INBOX")).isFalse()

        // The caller treats that sync as a first one and re-baselines; later syncs count again.
        baseline.establish("INBOX")
        assertThat(baseline.isCurrent("INBOX")).isTrue()
    }

    @Test
    fun baselineFromBeforeValidityWasRecordedAdoptsTheCurrentValue() {
        val storage = storageWithInbox(9)
        storage.getFolder("INBOX").setFolderExtraNumber("utNewMailBaseline", 1)
        val baseline = StoredFolderBaseline(storage)
        assertThat(baseline.isEstablished("INBOX")).isTrue()
        assertThat(baseline.isCurrent("INBOX")).isTrue()

        storage.getFolder("INBOX").setFolderExtraNumber("imapUidValidity", 10)
        assertThat(baseline.isCurrent("INBOX")).isFalse()
    }

    @Test
    fun baselineOfAFolderNotStoredYetIsNotEstablished() {
        val baseline = StoredFolderBaseline(emptyStorage())
        assertThat(baseline.isEstablished("INBOX")).isFalse()
        assertThat(baseline.isCurrent("INBOX")).isTrue()
    }

    @Test
    fun quietTimePostsNothingInsideTheWindowAndResumesAfter() {
        var inside = true
        val notifier = PostalNewMailNotifier(fake, quietTime = { inside })
        notifier.newMail(first, "Work", 2)
        assertThat(posted).isEmpty()
        inside = false
        notifier.newMail(first, "Work", 2)
        assertThat(posted).hasSize(1)
    }

    @Test
    fun accountWithNotificationsOffPostsNothing() {
        val notifier = PostalNewMailNotifier(fake, enabled = { it == second })
        notifier.newMail(first, "Work", 2)
        assertThat(posted).isEmpty()
        notifier.newMail(second, "Home", 2)
        assertThat(posted).hasSize(1)
    }

    @Test
    fun includeOutgoingMailIsOnUnlessTurnedOffAndIsKept() {
        val path = Files.createTempDirectory("notify-self").resolve("mail.sqlite")
        try {
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.notifiesForOwnMessages(first)).isTrue()
                settings.setNotifiesForOwnMessages(first, false)
            }
            MailDatabase(path).use { database ->
                val settings = UtAccountNotificationSettings(database)
                assertThat(settings.notifiesForOwnMessages(first)).isFalse()
                assertThat(settings.notifiesForOwnMessages(second)).isTrue()
            }
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-wal"))
            Files.deleteIfExists(path.resolveSibling("mail.sqlite-shm"))
            Files.deleteIfExists(path.parent)
        }
    }

    @Test
    fun quietTimeWindowAcrossMidnightFollowsTheStoredSetting() {
        fun clockAt(hour: Int, minute: Int) = object : kotlin.time.Clock {
            override fun now(): kotlin.time.Instant {
                val calendar = java.util.Calendar.getInstance()
                calendar.set(java.util.Calendar.HOUR_OF_DAY, hour)
                calendar.set(java.util.Calendar.MINUTE, minute)
                return kotlin.time.Instant.fromEpochMilliseconds(calendar.timeInMillis)
            }
        }
        val quiet = UtQuietTime(enabled = true, starts = "21:00", ends = "7:00", notificationsDuring = false)

        assertThat(quiet.suppressesAt(clockAt(23, 30))).isTrue()
        assertThat(quiet.suppressesAt(clockAt(3, 0))).isTrue()
        assertThat(quiet.suppressesAt(clockAt(12, 0))).isFalse()
        assertThat(quiet.copy(enabled = false).suppressesAt(clockAt(23, 30))).isFalse()
        assertThat(UtQuietTime().suppressesAt(clockAt(23, 30))).isFalse()
    }

    @Test
    fun tappingTheCardOpensThatAccountsInbox() {
        PostalNewMailNotifier(fake).newMail(first, "Work", 2)
        assertThat(posted[0].actions).isEqualTo(listOf("mail-demo://inbox/$first"))
    }

    @Test
    fun appNameCardAlsoOpensTheInboxWithoutNamingTheAccountInText() {
        PostalNewMailNotifier(fake, { LockscreenNotificationAppearance.AppName }).newMail(first, "Work", 4)
        assertThat(posted[0].actions).isEqualTo(listOf("mail-demo://inbox/$first"))
    }

    @Test
    fun payloadCarriesTheTapActions() {
        val payload = postalPayload(PostalCard("t", "s", "b", actions = listOf("mail-demo://inbox/x")))
        assertThat(payload).contains("\"actions\":[\"mail-demo://inbox/x\"]")
        assertThat(postalPayload(PostalCard("t", "s", "b"))).doesNotContain("actions")
    }
}
