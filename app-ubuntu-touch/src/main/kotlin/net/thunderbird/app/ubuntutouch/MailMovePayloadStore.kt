package net.thunderbird.app.ubuntutouch

import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId

internal data class MailMovePayloadInfo(val bytes: Long, val complete: Boolean, val effectiveDate: Long?) {
    override fun toString(): String = "MailMovePayloadInfo(redacted)"
}

/**
 * Immutable first-attempt message bytes, taken from Thunderbird's store when the attempt is claimed. They have no link
 * to live folders or messages, so reconciliation cannot erase them.
 */
internal class MailMovePayloadStore(private val database: MailDatabase, private val stores: UtMessageStoreProvider) {
    private val reads = StoreMailReads(stores)
    private val origins = MessageOriginStore(database)

    /** Caller owns the same SQL transaction that claims the attempt; a failed copy prevents any wire submission. */
    fun captureWithinClaim(action: MailMove) {
        check(Thread.holdsLock(database))
        if (info(action.account, action.id) != null) return
        val account = action.account
        check(origins.binding(account, action.source, action.uid) == action.binding) {
            "Unable to retain cached move payload"
        }
        val raw = checkNotNull(reads.raw(account, action.source, action.uid)) { "Unable to retain cached move payload" }
        val flags = reads.flags(account, action.source, action.uid)
        database.execute(
            "INSERT INTO move_payloads(id,mime,effective_date,complete,origin_binding) VALUES(?,?,?,?,?)",
            action.id,
            raw,
            reads.effectiveDate(account, action.source, action.uid),
            if (Flag.X_DOWNLOADED_FULL in flags) 1 else 0,
            action.binding,
        )
        flags.forEach { database.execute("INSERT INTO move_payload_flags(id,flag) VALUES(?,?)", action.id, it.name) }
    }

    fun info(account: AccountId, id: String): MailMovePayloadInfo? = database.query(
        """SELECT length(p.mime),p.complete,p.effective_date FROM move_payloads p JOIN mail_moves a ON a.id=p.id
            WHERE a.account=? AND a.id=?""",
        account.toString(),
        id,
    ) {
        MailMovePayloadInfo(getLong(0), getLong(1) != 0L, if (isNull(2)) null else getLong(2))
    }.singleOrNull()

    fun flags(account: AccountId, id: String): Set<Flag> = database.query(
        """SELECT f.flag FROM move_payload_flags f JOIN mail_moves a ON a.id=f.id WHERE a.account=? AND a.id=?""",
        account.toString(),
        id,
    ) { Flag.valueOf(getText(0)) }.toSet()

    fun page(account: AccountId, id: String, offset: Long): MailSourcePage {
        require(offset >= 0 && offset % SOURCE_PAGE_BYTES == 0L && offset < Long.MAX_VALUE)
        return database.query(
            """SELECT substr(p.mime,?,?),length(p.mime),p.complete FROM move_payloads p JOIN mail_moves a ON a.id=p.id
                WHERE a.account=? AND a.id=? AND (?<length(p.mime) OR (?=0 AND length(p.mime)=0))""",
            offset + 1,
            SOURCE_PAGE_BYTES,
            account.toString(),
            id,
            offset,
            offset,
        ) { MailSourcePage(offset, getLong(1), getLong(2) != 0L, getBlob(0)) }.singleOrNull()
            ?: error("Retained cached source page unavailable")
    }

    /** Automatic release is allowed only after exact bytes and provenance exist in the intended destination cache. */
    fun releaseAfterDestinationCache(expected: MailMove, targetUid: String) = database.transaction {
        require(expected.state == MailMoveState.COMPLETE)
        check(MailMoveStore(database, stores).get(expected.account, expected.id) == expected)
        if (info(expected.account, expected.id) == null) return@transaction
        val account = AccountSettingsStorage(database).all().single { it.id == expected.account }
        check(mailCacheBinding(account) == expected.binding)
        val retained = database.query(
            "SELECT mime,complete,origin_binding FROM move_payloads WHERE id=?",
            expected.id,
        ) { Triple(getBlob(0), getLong(1) != 0L, getText(2)) }.single()
        val (mime, complete, binding) = retained
        val verified = binding == expected.binding &&
            reads.uidValidity(expected.account, expected.target) == expected.targetValidity &&
            origins.binding(expected.account, expected.target, targetUid) == binding &&
            reads.raw(expected.account, expected.target, targetUid)?.contentEquals(mime) == true &&
            (!complete || Flag.X_DOWNLOADED_FULL in reads.flags(expected.account, expected.target, targetUid))
        check(verified) { "Destination cache is unverified; retained copy kept" }
        database.execute("DELETE FROM move_payloads WHERE id=?", expected.id)
    }
}
