package com.fsck.k9.notification

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import java.util.Calendar
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.testing.TestClock
import org.junit.Test

@OptIn(ExperimentalTime::class)
class NewMailNotificationRulesTest {
    private val rules = NewMailNotificationRules(TestLogger())
    private val clock = TestClock()
    private val defaults = NewMailAccountRules(
        isNotifyNewMail = true,
        isNotifySelfNewMail = true,
        isNotifyContactsMailOnly = false,
        isIgnoreChatMessages = false,
    )

    private fun message(
        isFolderVisible: Boolean = true,
        isFolderNotificationsEnabled: Boolean = true,
        isOld: Boolean = false,
        isSeen: Boolean = false,
        isChatMessage: Boolean = false,
        isFromOwnIdentity: Boolean = false,
        isFromKnownContact: Boolean = true,
    ) = NewMailCandidate(
        isFolderVisible,
        isFolderNotificationsEnabled,
        isOld,
        isSeen,
        isChatMessage,
        isFromOwnIdentity,
        { isFromKnownContact },
    )

    private fun setClockTo(time: String) {
        val (hour, minute) = time.split(':').map { it.toInt() }
        val calendar = Calendar.getInstance()
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        clock.changeTimeTo(Instant.fromEpochMilliseconds(calendar.timeInMillis))
    }

    private fun suppressed(
        starts: String,
        ends: String,
        enabled: Boolean = true,
        notificationsDuring: Boolean = false,
    ) =
        isSuppressedByQuietTime(enabled, notificationsDuring, starts, ends, clock)

    @Test
    fun `an ordinary new message is announced`() {
        assertThat(rules.shouldNotify(defaults, message())).isTrue()
    }

    @Test
    fun `account with new mail notifications off announces nothing`() {
        assertThat(rules.shouldNotify(defaults.copy(isNotifyNewMail = false), message())).isFalse()
    }

    @Test
    fun `folders that are hidden or have notifications off announce nothing`() {
        assertThat(rules.shouldNotify(defaults, message(isFolderVisible = false))).isFalse()
        assertThat(rules.shouldNotify(defaults, message(isFolderNotificationsEnabled = false))).isFalse()
    }

    @Test
    fun `old and read messages announce nothing`() {
        assertThat(rules.shouldNotify(defaults, message(isOld = true))).isFalse()
        assertThat(rules.shouldNotify(defaults, message(isSeen = true))).isFalse()
    }

    @Test
    fun `own messages are suppressed when include outgoing mail is off`() {
        val own = message(isFromOwnIdentity = true)

        assertThat(rules.shouldNotify(defaults.copy(isNotifySelfNewMail = false), own)).isFalse()
        assertThat(rules.shouldNotify(defaults.copy(isNotifySelfNewMail = true), own)).isTrue()
        assertThat(rules.shouldNotify(defaults.copy(isNotifySelfNewMail = false), message())).isTrue()
    }

    @Test
    fun `contacts only and chat filtering follow the account`() {
        val contactsOnly = defaults.copy(isNotifyContactsMailOnly = true)
        assertThat(rules.shouldNotify(contactsOnly, message(isFromKnownContact = false))).isFalse()
        assertThat(rules.shouldNotify(contactsOnly, message(isFromKnownContact = true))).isTrue()
        assertThat(rules.shouldNotify(defaults.copy(isIgnoreChatMessages = true), message(isChatMessage = true)))
            .isFalse()
    }

    @Test
    fun `quiet time across midnight suppresses late evening and early morning only`() {
        setClockTo("23:00")
        assertThat(suppressed("22:30", "06:45")).isTrue()
        setClockTo("02:00")
        assertThat(suppressed("22:30", "06:45")).isTrue()
        setClockTo("10:00")
        assertThat(suppressed("22:30", "06:45")).isFalse()
    }

    @Test
    fun `quiet time within one day suppresses inside the window only`() {
        setClockTo("12:00")
        assertThat(suppressed("09:00", "17:00")).isTrue()
        setClockTo("20:00")
        assertThat(suppressed("09:00", "17:00")).isFalse()
    }

    @Test
    fun `quiet time suppresses nothing when off or when only sound is muted`() {
        setClockTo("23:00")
        assertThat(suppressed("22:30", "06:45", enabled = false)).isFalse()
        assertThat(suppressed("22:30", "06:45", notificationsDuring = true)).isFalse()
    }

    @Test
    fun `an unreadable quiet time window suppresses nothing`() {
        setClockTo("23:00")
        assertThat(suppressed("late", "early")).isFalse()
        assertThat(suppressed("", "")).isFalse()
    }
}
