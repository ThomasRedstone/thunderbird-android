package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.common.AccountCommonExternalContract
import app.k9mail.feature.account.common.domain.entity.AccountState
import app.k9mail.feature.account.common.domain.entity.AuthorizationState
import app.k9mail.feature.account.edit.AccountEditExternalContract
import app.k9mail.feature.account.edit.AccountEditExternalContract.AccountUpdaterFailure
import app.k9mail.feature.account.edit.AccountEditExternalContract.AccountUpdaterResult
import com.fsck.k9.mail.ServerSettings
import com.fsck.k9.mail.store.imap.ImapStoreSettings
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.thunderbird.feature.account.AccountId

/**
 * Feeds Thunderbird's edit-server-settings screens from the Ubuntu Touch account store.
 *
 * The screens work on [ServerSettings] that carry the password, while the store keeps passwords in the system keyring.
 * Both passwords are read back here so the form can show them, exactly as Thunderbird's own loader does.
 * OAuth accounts are not offered for editing: their sign-in is configured elsewhere and stays untouched.
 */
internal class UtAccountStateLoader(
    private val manager: UtAccountManager,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AccountCommonExternalContract.AccountStateLoader {
    @Suppress("TooGenericExceptionCaught")
    override suspend fun loadAccountState(accountId: AccountId): AccountState? = withContext(dispatcher) {
        try {
            val account = manager.findById(accountId)?.takeUnless { it.isOAuth } ?: return@withContext null
            val passwords = manager.passwords(accountId)
            AccountState(
                id = account.id,
                emailAddress = account.address,
                incomingServerSettings = account.incoming.copy(
                    password = passwords.incoming,
                    extra = ImapStoreSettings.createExtra(
                        autoDetectNamespace = true,
                        pathPrefix = null,
                        useCompression = false,
                        sendClientInfo = false,
                    ),
                ),
                outgoingServerSettings = account.outgoing.copy(password = passwords.outgoing),
                authorizationState = null,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Never carry the cause: a keyring failure message must not reach the screen or a log.
            null
        }
    }
}

/**
 * Saves one edited server of an existing account. The server is stored without its password; a changed password
 * replaces the stored pair under a new credential key, an unchanged one is left in the keyring.
 */
internal class UtAccountServerSettingsUpdater(
    private val manager: UtAccountManager,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AccountEditExternalContract.AccountServerSettingsUpdater {
    @Suppress("TooGenericExceptionCaught")
    override suspend fun updateServerSettings(
        accountId: AccountId,
        isIncoming: Boolean,
        serverSettings: ServerSettings,
        authorizationState: AuthorizationState?,
    ): AccountUpdaterResult = withContext(dispatcher) {
        try {
            update(accountId, isIncoming, serverSettings)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AccountUpdaterResult.Failure(AccountUpdaterFailure.UnknownError(error))
        }
    }

    private fun update(accountId: AccountId, isIncoming: Boolean, edited: ServerSettings): AccountUpdaterResult {
        val current = manager.findById(accountId)
            ?: return AccountUpdaterResult.Failure(AccountUpdaterFailure.AccountNotFound(accountId))
        require(!current.isOAuth) { "OAuth accounts are not edited here" }
        val stored = edited.copy(password = null, extra = emptyMap())
        val updated = if (isIncoming) current.copy(incoming = stored) else current.copy(outgoing = stored)
        val old = manager.passwords(accountId)
        val entered = edited.password.orEmpty()
        val changed = entered.isNotEmpty() && entered != (if (isIncoming) old.incoming else old.outgoing)
        if (changed) {
            val passwords = if (isIncoming) {
                AccountPasswords(entered, old.outgoing)
            } else {
                AccountPasswords(old.incoming, entered)
            }
            manager.replaceAccountAndPasswords(updated, passwords)
        } else {
            manager.updateSync(accountId) { updated }
        }
        return AccountUpdaterResult.Success(accountId)
    }
}
