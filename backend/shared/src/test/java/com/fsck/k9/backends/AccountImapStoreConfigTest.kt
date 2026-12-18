package com.fsck.k9.backends

import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import com.fsck.k9.mail.store.imap.ImapClientInfo
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

class AccountImapStoreConfigTest {
    private val account = createTestAccount(AccountIdFactory.create())
    private val accountManager = FakeLegacyAccountManager(listOf(account))

    private val testSubject = AccountImapStoreConfig(
        accountManager = accountManager,
        accountId = account.id,
        clientInfo = ImapClientInfo(appName = "App", appVersion = "1.0"),
    )

    @Test
    fun `should use settings changed after the config was created`() {
        // Arrange
        assertThat(testSubject.isSubscribedFoldersOnly()).isFalse()
        assertThat(testSubject.isExpungeImmediately()).isFalse()

        // Act
        accountManager.updateSync(account.id) {
            it.copy(isSubscribedFoldersOnly = true, expungePolicy = Expunge.EXPUNGE_IMMEDIATELY)
        }

        // Assert
        assertThat(testSubject.isSubscribedFoldersOnly()).isTrue()
        assertThat(testSubject.isExpungeImmediately()).isTrue()
    }

    @Test
    fun `should return false for a removed account`() {
        val testSubject = AccountImapStoreConfig(
            accountManager = FakeLegacyAccountManager(),
            accountId = account.id,
            clientInfo = ImapClientInfo(appName = "App", appVersion = "1.0"),
        )

        assertThat(testSubject.isSubscribedFoldersOnly()).isFalse()
        assertThat(testSubject.isExpungeImmediately()).isFalse()
    }
}
