package net.thunderbird.app.ubuntutouch

import app.k9mail.feature.account.setup.ui.options.sync.CheckFrequencyNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_mail_check_only_while_open
import net.thunderbird.app.ubuntutouch.settings.UtAccountSyncSettings
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.settings.impl.ui.fetchingMail.MailCheckScheduleNote
import net.thunderbird.feature.mail.message.list.ui.component.MessageListScrollPolicy
import org.jetbrains.compose.resources.getString
import org.koin.dsl.module
import org.koin.dsl.onClose

/**
 * Foreground mail checks. The check is the start-up sync (folder list and Inbox) on the repository without check
 * tracking, because [UtInboxChecks] has already recorded it.
 */
internal fun utForegroundSyncDiModule(testMode: TestMode?) = module {
    single { MailCheckScheduleNote { runBlocking { getString(Res.string.ut_mail_check_only_while_open) } } }
    single { CheckFrequencyNote { get<MailCheckScheduleNote>().description() } }
    single { MessageListScrollPolicy(followNewMessagesAtTop = true) }
    single { UtInboxChecks() }
    single<LiveMailRepository> { CheckTrackingMailRepository(get<PersistentLiveMailRepository>(), get()) }
    single { parameters ->
        val accounts = get<UtAccountManager>()
        val engine = get<UtSharedSync>()
        val repository = get<PersistentLiveMailRepository>()
        UtForegroundSync(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            accounts = accounts.observeAll().map { all -> all.map { it.id } },
            settingsChanged = get<UtAccountSyncSettings>().changes,
            account = engine::legacyAccount,
            checks = get(),
            check = repository::refreshStartup,
            period = checkPeriod(testMode),
            signIns = accounts.signIns(),
            diagnostics = get(),
            initiallyForeground = parameters.getOrNull<Boolean>() ?: true,
        )
    } onClose { it?.close() }
}

/**
 * What each account logs in with. A saved password gets a new credential key, and so does a re-authorisation; a
 * refreshed OAuth token does not.
 */
internal fun UtAccountManager.signIns(): Flow<Map<AccountId, Any>> = observeAll().map { all ->
    all.associate { it.id to Triple(it.credentialKey, it.incoming, it.outgoing) }
}
