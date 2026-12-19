package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.ConnectionSecurity
import com.fsck.k9.mail.ServerSettings
import java.util.UUID
import net.thunderbird.components.core.logging.testing.TestLogger
import net.thunderbird.feature.account.AccountIdFactory

/** IMAP settings for a fixture server; the matching SMTP settings are [ServerSettings.copy] with type "smtp". */
internal fun fixtureImap(host: String, port: Int, security: ConnectionSecurity) =
    ServerSettings("imap", host, port, security, AuthType.PLAIN, "fixture", null, null)

/** A stored fixture account over [imap], with SMTP on [smtp] (the same endpoint by default). */
internal fun fixtureAccount(
    manager: UtAccountManager,
    name: String,
    imap: ServerSettings,
    smtp: ServerSettings = imap.copy(type = "smtp"),
): UtMailAccount {
    val account = UtMailAccount(
        AccountIdFactory.create(),
        name,
        "fixture@example.invalid",
        imap,
        smtp,
        UUID.randomUUID().toString(),
    )
    manager.createWithPasswords(account, AccountPasswords("fixture", "fixture"))
    return account
}

/**
 * Sends one plain message the way the composer does: queued into Thunderbird's Outbox, then sent at once, with no
 * Sent copy filed. Returns the notice the composer would show.
 */
internal fun sendFixtureMail(
    shared: UtSharedSync,
    database: MailDatabase,
    stores: UtMessageStoreProvider,
    accounts: UtAccountManager,
    account: UtMailAccount,
    seed: ResponseSeed,
): String? {
    SentCopyStore(database, stores).seed(account.id, NO_FOLDER)
    val drafts = OutgoingMailStore(database)
    val outbox = SharedComposerOutbox(shared, drafts, accounts, ComposerDraftMirror(database, shared))
    val queued = outbox.queue(account, drafts.create(account.id, seed).id, null)
    return outbox.send(account.id, queued.id, MailOperation(), false, false)
}

/**
 * A repository over [stores] for tests that read the local cache. Its engine is real but is never asked to connect,
 * so nothing here touches a network.
 */
internal fun localRepository(
    database: MailDatabase,
    manager: UtAccountManager,
    stores: UtMessageStoreProvider,
    logger: net.thunderbird.components.core.logging.Logger = TestLogger(),
    bodyHtml: MessageBodyHtml? = null,
): PersistentLiveMailRepository = PersistentLiveMailRepository(
    database,
    stores,
    bodyHtml,
    shared = fixtureEngine(manager, stores, database, JvmTrustedSocketFactory(), logger),
    accounts = manager,
)

/** The shared engine over [stores], with new-mail notifications ignored and every feature flag off. */
internal fun fixtureEngine(
    manager: UtAccountManager,
    stores: UtMessageStoreProvider,
    database: MailDatabase,
    sockets: com.fsck.k9.mail.ssl.TrustedSocketFactory,
    logger: net.thunderbird.components.core.logging.Logger = TestLogger(),
): UtSharedSync = buildUtSharedSync(
    ut = manager,
    stores = stores,
    database = database,
    sockets = sockets,
    oauth = null,
    logger = logger,
    featureFlags = net.thunderbird.core.featureflag.FeatureFlagProvider {
        net.thunderbird.core.featureflag.FeatureFlagResult.Disabled
    },
    newMail = NewMailNotifier { _, _, _ -> },
)
