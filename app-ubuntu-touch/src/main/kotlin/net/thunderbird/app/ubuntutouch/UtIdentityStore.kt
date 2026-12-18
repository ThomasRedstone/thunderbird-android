package net.thunderbird.app.ubuntutouch

import java.util.UUID
import net.thunderbird.core.android.account.Identity
import net.thunderbird.feature.account.AccountId

/** An [Identity] with the stable id a draft remembers it by, so reordering identities never changes a draft's From. */
internal data class StoredIdentity(val id: String, val identity: Identity) {
    override fun toString(): String = "StoredIdentity(redacted)"
}

/**
 * Ubuntu Touch adapter for Thunderbird's per-account identities (name, address, signature, signature use, Reply-To).
 *
 * Identities live in side tables created on first use, which leaves the versioned mail schema untouched. The first
 * time an account is read it has no rows; its first identity is then made from the account's name and address and
 * from the account's old UT signature (`signatures` table), which is the one-off signature migration. That table is
 * never written again. Position 0 is the default identity, as in Thunderbird.
 */
internal class UtIdentityStore(private val database: MailDatabase) {
    init {
        database.execute(
            """CREATE TABLE IF NOT EXISTS account_identities(
                account TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
                position INTEGER NOT NULL, id TEXT NOT NULL, description TEXT, name TEXT, email TEXT NOT NULL,
                signature TEXT, signature_use INTEGER NOT NULL, reply_to TEXT,
                PRIMARY KEY(account, position))""",
        )
        database.execute(
            """CREATE TABLE IF NOT EXISTS outgoing_identity(
                outgoing TEXT PRIMARY KEY NOT NULL REFERENCES outgoing(id) ON DELETE CASCADE,
                identity_id TEXT NOT NULL)""",
        )
    }

    /** The account's identities, default first. Never empty: a new account gets one from its own details. */
    @Synchronized
    fun list(account: UtMailAccount): List<StoredIdentity> {
        val stored = read(account.id)
        if (stored.isNotEmpty()) return stored
        val seeded = listOf(StoredIdentity(UUID.randomUUID().toString(), migratedFirstIdentity(account)))
        write(account.id, seeded)
        return seeded
    }

    @Synchronized
    fun save(account: UtMailAccount, identities: List<StoredIdentity>) {
        require(identities.isNotEmpty()) { "An account keeps at least one identity" }
        write(account.id, identities)
    }

    /** The identity picked for a draft, or the default when none was picked or the picked one was removed. */
    fun forDraft(account: UtMailAccount, outgoing: String): StoredIdentity {
        val all = list(account)
        val picked = database.query("SELECT identity_id FROM outgoing_identity WHERE outgoing=?", outgoing) {
            getText(0)
        }.singleOrNull()
        return all.firstOrNull { it.id == picked } ?: all.first()
    }

    fun pick(outgoing: String, identity: StoredIdentity) {
        database.execute(
            """INSERT INTO outgoing_identity(outgoing,identity_id) VALUES(?,?)
                ON CONFLICT(outgoing) DO UPDATE SET identity_id=excluded.identity_id""",
            outgoing,
            identity.id,
        )
    }

    private fun read(account: AccountId): List<StoredIdentity> = database.query(
        """SELECT id,description,name,email,signature,signature_use,reply_to
            FROM account_identities WHERE account=? ORDER BY position""",
        account.toString(),
    ) {
        StoredIdentity(
            getText(0),
            Identity(
                description = if (isNull(1)) null else getText(1),
                name = if (isNull(2)) null else getText(2),
                email = getText(COL_EMAIL),
                signature = if (isNull(COL_SIGNATURE)) null else getText(COL_SIGNATURE),
                signatureUse = getLong(COL_SIGNATURE_USE) != 0L,
                replyTo = if (isNull(COL_REPLY_TO)) null else getText(COL_REPLY_TO),
            ),
        )
    }

    private fun write(account: AccountId, identities: List<StoredIdentity>) = database.transaction {
        database.execute("DELETE FROM account_identities WHERE account=?", account.toString())
        identities.forEachIndexed { position, stored ->
            val identity = stored.identity
            database.execute(
                """INSERT INTO account_identities(account,position,id,description,name,email,signature,
                    signature_use,reply_to) VALUES(?,?,?,?,?,?,?,?,?)""",
                account.toString(),
                position,
                stored.id,
                identity.description,
                identity.name,
                identity.email.orEmpty(),
                identity.signature,
                if (identity.signatureUse) 1 else 0,
                identity.replyTo,
            )
        }
    }

    private fun migratedFirstIdentity(account: UtMailAccount): Identity {
        val legacy = MailSignatureStore(database).read(account.id)
        return Identity(
            name = account.displayName,
            email = account.address,
            signature = legacy.text.ifBlank { null },
            signatureUse = legacy.enabled && legacy.text.isNotBlank(),
        )
    }
}

private const val COL_EMAIL = 3
private const val COL_SIGNATURE = 4
private const val COL_SIGNATURE_USE = 5
private const val COL_REPLY_TO = 6
