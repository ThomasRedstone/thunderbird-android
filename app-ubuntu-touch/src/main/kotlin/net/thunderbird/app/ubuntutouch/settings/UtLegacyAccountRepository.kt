package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.utLegacyAccount
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountRepository
import net.thunderbird.feature.account.AccountCapabilities
import net.thunderbird.feature.account.AccountId

/**
 * Serves Thunderbird's per account settings screens: the legacy account as the shared sync engine sees it (defaults
 * of `utLegacyAccount`, then the stored settings), and saves what the screens change to [UtAccountLegacySettings].
 */
internal class UtLegacyAccountRepository(
    private val accounts: UtAccountManager,
    private val settings: UtAccountLegacySettings,
) : LegacyAccountRepository {
    override fun observeById(accountId: AccountId): Flow<LegacyAccount?> =
        combine(accounts.observeById(accountId), settings.changes) { account, _ -> account }
            .map { account -> account?.let { settings.apply(utLegacyAccount(it, passwords = null)) } }
            .flowOn(Dispatchers.IO)

    override suspend fun update(accountId: AccountId, transform: (LegacyAccount) -> LegacyAccount): LegacyAccount? =
        withContext(Dispatchers.IO) {
            val account = accounts.findById(accountId) ?: return@withContext null
            val before = settings.apply(utLegacyAccount(account, passwords = null))
            val after = transform(before)
            settings.save(accountId, before, after)
            after
        }
}

/** Every UT account is IMAP, which can take uploads, so Thunderbird offers the upload row. */
internal class UtAccountCapabilities : AccountCapabilities {
    override fun supportsUpload(accountId: AccountId): Boolean = true
}
