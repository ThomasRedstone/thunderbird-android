package com.fsck.k9.backends

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isInstanceOf
import com.fsck.k9.backend.imap.ImapBackend
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.store.imap.DefaultImapStoreFactory
import net.thunderbird.backend.api.BackendStorageFactory
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import org.junit.Test

/**
 * Shows that the JVM factory builds an [ImapBackend] from fakes alone, without Android or a mail server.
 */
class DefaultImapBackendFactoryTest {
    private val requestedTokenProviders = mutableListOf<AccountId>()

    private fun createFactory(accountManager: FakeLegacyAccountManager): DefaultImapBackendFactory {
        return DefaultImapBackendFactory(
            accountManager = accountManager,
            powerManager = unusedStub(),
            idleRefreshManager = unusedStub(),
            backendStorageFactory = BackendStorageFactory { unusedStub() },
            trustedSocketFactory = unusedStub(),
            oAuth2TokenProviderCreator = { accountId ->
                requestedTokenProviders.add(accountId)
                unusedStub()
            },
            clientInfoAppName = "Test",
            clientInfoAppVersion = "1.0",
            logger = TestLogger(),
            imapStoreFactory = DefaultImapStoreFactory(),
        )
    }

    @Test
    fun `should build an ImapBackend for a password account without asking for an OAuth token provider`() {
        val account = createTestAccount(AccountIdFactory.create())
        val factory = createFactory(FakeLegacyAccountManager(listOf(account)))

        val backend = factory.createBackend(account.id)

        assertThat(backend).isInstanceOf<ImapBackend>()
        assertThat(requestedTokenProviders).isEmpty()
    }

    @Test
    fun `should ask for an OAuth token provider when the account uses XOAUTH2`() {
        val account = createTestAccount(AccountIdFactory.create(), AuthType.XOAUTH2)
        val factory = createFactory(FakeLegacyAccountManager(listOf(account)))

        factory.createBackend(account.id)

        // One token provider each for the IMAP store and the SMTP transport, both XOAUTH2 here.
        assertThat(requestedTokenProviders).containsExactly(account.id, account.id)
    }

    @Test(expected = IllegalStateException::class)
    fun `should fail for an unknown account`() {
        createFactory(FakeLegacyAccountManager()).createBackend(AccountIdFactory.create())
    }
}

private fun BackendStorageFactory(block: (AccountId) -> com.fsck.k9.backend.api.BackendStorage) =
    object : BackendStorageFactory {
        override fun createBackendStorage(accountId: AccountId) = block(accountId)
    }
