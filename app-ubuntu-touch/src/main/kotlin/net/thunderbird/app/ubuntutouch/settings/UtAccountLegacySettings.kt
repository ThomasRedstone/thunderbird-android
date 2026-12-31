package net.thunderbird.app.ubuntutouch.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.core.android.account.DeletePolicy
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.MessageFormat
import net.thunderbird.core.android.account.QuoteStyle
import net.thunderbird.core.android.account.ShowPictures
import net.thunderbird.feature.account.AccountId

/**
 * The per account settings Thunderbird's reading, fetching, sending and search screens edit, kept in a small side
 * table created on first use (the versioned mail schema is untouched).
 *
 * Only values the user changed are stored, one row per setting, so an account that was never configured keeps the
 * defaults of `utLegacyAccount`. The mail check interval stays in [UtAccountSyncSettings], where earlier versions
 * already kept it. Values the engine does not read yet (see the settings port plan) are stored all the same.
 */
internal class UtAccountLegacySettings(
    private val database: MailDatabase,
    private val sync: UtAccountSyncSettings,
) {
    private val version = MutableStateFlow(0)

    init {
        database.execute(
            "CREATE TABLE IF NOT EXISTS account_legacy_settings(" +
                "account TEXT NOT NULL, key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(account, key))",
        )
    }

    /** Changes with every save, so observers re-read the account. */
    val changes: StateFlow<Int> = version

    /** [base] with every stored value applied. Blocking; IO callers only. */
    fun apply(base: LegacyAccount): LegacyAccount {
        val stored = database.query(
            "SELECT key,value FROM account_legacy_settings WHERE account=?",
            base.id.toString(),
        ) { getText(0) to getText(1) }.toMap()
        val withStored = FIELDS.fold(base) { account, field ->
            stored[field.key]?.let { field.write(account, it) } ?: account
        }
        return withStored.copy(automaticCheckIntervalMinutes = sync.intervalMinutes(base.id))
    }

    /**
     * Where the signature goes in a reply: before the quote only when the account says so and the reply is above the
     * quote (Thunderbird's reply-after-quote applies to the prefix style only). Blocking; IO callers only.
     */
    fun signatureBeforeQuote(id: AccountId): Boolean {
        val stored = database.query(
            "SELECT key,value FROM account_legacy_settings WHERE account=?",
            id.toString(),
        ) { getText(0) to getText(1) }.toMap()
        val before = stored["signatureBeforeQuotedText"] == "true"
        val afterQuote =
            stored["replyAfterQuote"] == "true" && stored["quoteStyle"].let { it == null || it == "PREFIX" }
        return before && !afterQuote
    }

    /**
     * The folder hierarchy delimiter the server last reported for the account (Android keeps it in the account's
     * settings as `folderPathDelimiter`), or null before the first folder list refresh. Blocking; IO callers only.
     */
    fun folderPathDelimiter(id: AccountId): String? = database.query(
        "SELECT value FROM account_legacy_settings WHERE account=? AND key=?",
        id.toString(),
        FOLDER_PATH_DELIMITER,
    ) { getText(0) }.firstOrNull()

    /** Keeps the delimiter the engine learned from the server's folder list. Blocking; IO callers only. */
    fun setFolderPathDelimiter(id: AccountId, delimiter: String) {
        database.execute(
            """INSERT INTO account_legacy_settings(account,key,value) VALUES(?,?,?)
                ON CONFLICT(account,key) DO UPDATE SET value=excluded.value""",
            id.toString(),
            FOLDER_PATH_DELIMITER,
            delimiter,
        )
    }

    /** Stores the settings that differ between [before] and [after]. Blocking; IO callers only. */
    fun save(id: AccountId, before: LegacyAccount, after: LegacyAccount) {
        database.transaction {
            FIELDS.forEach { field ->
                val value = field.read(after)
                if (value != field.read(before)) {
                    database.execute(
                        """INSERT INTO account_legacy_settings(account,key,value) VALUES(?,?,?)
                            ON CONFLICT(account,key) DO UPDATE SET value=excluded.value""",
                        id.toString(),
                        field.key,
                        value,
                    )
                }
            }
            if (after.automaticCheckIntervalMinutes != before.automaticCheckIntervalMinutes) {
                sync.setIntervalMinutes(id, after.automaticCheckIntervalMinutes)
            }
        }
        version.value++
    }

    private class Field(
        val key: String,
        val read: (LegacyAccount) -> String,
        val write: (LegacyAccount, String) -> LegacyAccount,
    )

    private companion object {
        const val FOLDER_PATH_DELIMITER = "folderPathDelimiter"

        fun bool(key: String, get: (LegacyAccount) -> Boolean, set: (LegacyAccount, Boolean) -> LegacyAccount) =
            Field(key, { get(it).toString() }, { account, text ->
                text.toBooleanStrictOrNull()?.let { set(account, it) }
                    ?: account
            })

        fun int(key: String, get: (LegacyAccount) -> Int, set: (LegacyAccount, Int) -> LegacyAccount) =
            Field(key, { get(it).toString() }, { account, text ->
                text.toIntOrNull()?.let { set(account, it) }
                    ?: account
            })

        inline fun <reified E : Enum<E>> choice(
            key: String,
            noinline get: (LegacyAccount) -> E,
            noinline set: (LegacyAccount, E) -> LegacyAccount,
        ) = Field(
            key,
            { get(it).name },
            { account, text -> enumValues<E>().firstOrNull { it.name == text }?.let { set(account, it) } ?: account },
        )

        val FIELDS: List<Field> = listOf(
            // Reading mail
            choice<ShowPictures>("showPictures", { it.showPictures }, { a, v -> a.copy(showPictures = v) }),
            bool("markAsReadOnView", {
                it.isMarkMessageAsReadOnView
            }, { a, v -> a.copy(isMarkMessageAsReadOnView = v) }),
            // Fetching mail
            int("displayCount", { it.displayCount }, { a, v -> a.copy(displayCount = v) }),
            int("maximumPolledMessageAge", {
                it.maximumPolledMessageAge
            }, { a, v -> a.copy(maximumPolledMessageAge = v) }),
            int(
                "maximumAutoDownloadMessageSize",
                { it.maximumAutoDownloadMessageSize },
                { a, v -> a.copy(maximumAutoDownloadMessageSize = v) },
            ),
            bool("syncRemoteDeletions", { it.isSyncRemoteDeletions }, { a, v -> a.copy(isSyncRemoteDeletions = v) }),
            bool("markAsReadOnDelete", {
                it.isMarkMessageAsReadOnDelete
            }, { a, v -> a.copy(isMarkMessageAsReadOnDelete = v) }),
            choice<DeletePolicy>("deletePolicy", { it.deletePolicy }, { a, v -> a.copy(deletePolicy = v) }),
            choice<Expunge>("expungePolicy", { it.expungePolicy }, { a, v -> a.copy(expungePolicy = v) }),
            int("maxPushFolders", { it.maxPushFolders }, { a, v -> a.copy(maxPushFolders = v) }),
            int("idleRefreshMinutes", { it.idleRefreshMinutes }, { a, v -> a.copy(idleRefreshMinutes = v) }),
            // Sending mail
            choice<MessageFormat>("messageFormat", { it.messageFormat }, { a, v -> a.copy(messageFormat = v) }),
            bool("alwaysShowCcBcc", { it.isAlwaysShowCcBcc }, { a, v -> a.copy(isAlwaysShowCcBcc = v) }),
            bool("messageReadReceipt", { it.isMessageReadReceipt }, { a, v -> a.copy(isMessageReadReceipt = v) }),
            choice<QuoteStyle>("quoteStyle", { it.quoteStyle }, { a, v -> a.copy(quoteStyle = v) }),
            bool("defaultQuotedTextShown", {
                it.isDefaultQuotedTextShown
            }, { a, v -> a.copy(isDefaultQuotedTextShown = v) }),
            bool("replyAfterQuote", { it.isReplyAfterQuote }, { a, v -> a.copy(isReplyAfterQuote = v) }),
            bool("signatureBeforeQuotedText", {
                it.isSignatureBeforeQuotedText
            }, { a, v -> a.copy(isSignatureBeforeQuotedText = v) }),
            bool("stripSignature", { it.isStripSignature }, { a, v -> a.copy(isStripSignature = v) }),
            Field("quotePrefix", { it.quotePrefix.orEmpty() }, { a, v -> a.copy(quotePrefix = v) }),
            bool("uploadSentMessages", { it.isUploadSentMessages }, { a, v -> a.copy(isUploadSentMessages = v) }),
            // Search
            int("remoteSearchNumResults", {
                it.remoteSearchNumResults
            }, { a, v -> a.copy(remoteSearchNumResults = v) }),
            // Learned from the server, not edited: see setFolderPathDelimiter.
            Field(FOLDER_PATH_DELIMITER, { it.folderPathDelimiter }, { a, v -> a.copy(folderPathDelimiter = v) }),
        )
    }
}
