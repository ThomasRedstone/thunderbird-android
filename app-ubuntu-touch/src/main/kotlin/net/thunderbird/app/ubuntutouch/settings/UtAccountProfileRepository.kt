package net.thunderbird.app.ubuntutouch.settings

import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.MailDatabase
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtMailAccount
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.avatar.Avatar
import net.thunderbird.feature.account.avatar.AvatarMonogramCreator
import net.thunderbird.feature.account.profile.AccountProfile
import net.thunderbird.feature.account.profile.AccountProfileRepository

/**
 * Ubuntu Touch adapter for the shared [AccountProfileRepository].
 *
 * The account name lives with the account itself. Colour and avatar have no home in the account schema, so they
 * are kept in a small side table created on first use. That leaves the versioned mail schema untouched.
 */
internal class UtAccountProfileRepository(
    private val accounts: UtAccountManager,
    private val database: MailDatabase,
    private val monogramCreator: AvatarMonogramCreator,
    private val colors: List<Int> = UT_ACCOUNT_COLORS,
) : AccountProfileRepository {
    private val sidecarVersion = MutableStateFlow(0)

    init {
        database.execute(
            """CREATE TABLE IF NOT EXISTS account_profile(
                account TEXT PRIMARY KEY NOT NULL,
                color INTEGER,
                avatar_kind TEXT,
                avatar_value TEXT)""",
        )
    }

    override fun getAll(): Flow<List<AccountProfile>> = accounts.observeAll()
        .combine(sidecarVersion) { list, _ -> list.map(::profileOf) }
        .flowOn(Dispatchers.IO)
        .distinctUntilChanged()

    override fun getById(id: AccountId): Flow<AccountProfile?> = accounts.observeById(id)
        .combine(sidecarVersion) { account, _ -> account?.let(::profileOf) }
        .flowOn(Dispatchers.IO)
        .distinctUntilChanged()

    override suspend fun update(accountProfile: AccountProfile) = withContext(Dispatchers.IO) {
        accounts.update(accountProfile.id) { it.copy(displayName = accountProfile.name) }
        val (kind, value) = when (val avatar = accountProfile.avatar) {
            is Avatar.Monogram -> "monogram" to avatar.value
            is Avatar.Image -> "image" to avatar.uri
            is Avatar.Icon -> "icon" to avatar.name
        }
        database.execute(
            """INSERT INTO account_profile(account,color,avatar_kind,avatar_value) VALUES(?,?,?,?)
                ON CONFLICT(account) DO UPDATE SET color=excluded.color,
                avatar_kind=excluded.avatar_kind,avatar_value=excluded.avatar_value""",
            accountProfile.id.toString(),
            accountProfile.color,
            kind,
            value,
        )
        sidecarVersion.value += 1
    }

    private fun profileOf(account: UtMailAccount): AccountProfile {
        val row = database.query(
            "SELECT color,avatar_kind,avatar_value FROM account_profile WHERE account=?",
            account.id.toString(),
            read = ::readRow,
        ).firstOrNull()
        val avatar = when (row?.kind) {
            "image" -> Avatar.Image(account.id, row.value.orEmpty())

            "icon" -> Avatar.Icon(account.id, row.value.orEmpty())

            else -> Avatar.Monogram(
                account.id,
                row?.value?.takeIf { it.isNotBlank() } ?: monogramCreator.create(account.displayName, account.address),
            )
        }
        return AccountProfile(
            id = account.id,
            name = account.displayName,
            color = row?.color ?: colors[Math.floorMod(account.id.hashCode(), colors.size)],
            avatar = avatar,
        )
    }

    private class Row(val color: Int?, val kind: String?, val value: String?)

    private fun readRow(statement: SQLiteStatement) = Row(
        color = if (statement.isNull(0)) null else statement.getLong(0).toInt(),
        kind = if (statement.isNull(1)) null else statement.getText(1),
        value = if (statement.isNull(2)) null else statement.getText(2),
    )
}

/** Account colour choices, the Thunderbird palette. */
@Suppress("MagicNumber") // ARGB colour literals.
internal val UT_ACCOUNT_COLORS: List<Int> = listOf(
    0xFFFFB300, 0xFFFB8C00, 0xFFF4511E, 0xFFE53935, 0xFFC0CA33, 0xFF7CB342, 0xFF388E3C, 0xFF00897B,
    0xFF00ACC1, 0xFF039BE5, 0xFF1976D2, 0xFF3949AB, 0xFFE91E63, 0xFF8E24AA, 0xFF5E35B1, 0xFF455A64,
).map { it.toInt() }
