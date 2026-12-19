package net.thunderbird.app.ubuntutouch

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import net.thunderbird.app.ubuntutouch.ui.LiveMailState
import net.thunderbird.core.android.account.SortType
import net.thunderbird.feature.account.AccountId

/** Atomic private display preferences. Legacy global values default unconfigured views. IO callers only. */
internal class MailSortPreferences(private val path: Path) {
    fun read(context: MailSortContext? = null): MailSort {
        val destination = contextPath(context)
        val value = try {
            Files.newInputStream(destination).use {
                val bytes = it.readNBytes(MAX_VALUE_BYTES + 1)
                if (bytes.size > MAX_VALUE_BYTES) "" else bytes.toString(Charsets.UTF_8)
            }
        } catch (_: NoSuchFileException) {
            return if (context == null) MailSort.NEWEST else read()
        }
        return parseMailSort(value) ?: MailSort.NEWEST
    }

    fun save(sort: MailSort, context: MailSortContext? = null) {
        val destination = contextPath(context)
        val temporary = Files.createTempFile(
            path.toAbsolutePath().parent,
            ".mail-sort-",
            ".tmp",
            PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
        )
        try {
            Files.writeString(temporary, sort.serialize())
            FileChannel.open(temporary, StandardOpenOption.WRITE).use { it.force(true) }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
    private fun contextPath(context: MailSortContext?): Path {
        if (context == null) return path
        val identity = "${context.scope.name}\u0000${context.account.orEmptyId()}\u0000${context.folder.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        val suffix = digest.joinToString("") { "%02x".format(it) }
        return path.resolveSibling("${path.fileName}.$suffix")
    }
}

private fun AccountId?.orEmptyId(): String = this?.toString().orEmpty()

/** Folder IDs and account identities stay opaque in diagnostics and preference filenames. */
internal data class MailSortContext(
    val scope: CachedSearchScope,
    val account: AccountId? = null,
    val folder: String? = null,
) {
    init {
        require(
            when (scope) {
                CachedSearchScope.FOLDER -> account != null && folder != null
                CachedSearchScope.ACCOUNT -> account != null && folder == null
                CachedSearchScope.ALL_ACCOUNTS, CachedSearchScope.UNIFIED_INBOX -> account == null && folder == null
            },
        )
    }

    override fun toString(): String = "MailSortContext(redacted)"
}

internal fun LiveMailState.sortContext(): MailSortContext? {
    if (folder == null) return null
    return when (searchScope) {
        CachedSearchScope.FOLDER -> MailSortContext(searchScope, checkNotNull(account), folder.id)
        CachedSearchScope.ACCOUNT -> MailSortContext(searchScope, checkNotNull(account))
        CachedSearchScope.ALL_ACCOUNTS, CachedSearchScope.UNIFIED_INBOX -> MailSortContext(searchScope)
    }
}

private const val MAX_VALUE_BYTES = 1024

/** Thunderbird's own storage keys for a legacy account's sort: the type, then each type's remembered direction. */
internal const val SORT_TYPE_KEY = "sortTypeEnum"
internal const val SORT_ASCENDING_KEY_PREFIX = "sortAscending."

internal fun MailSort.serialize(): String = buildString {
    appendLine("$SORT_TYPE_KEY=${type.name}")
    SortType.entries.forEach { appendLine("$SORT_ASCENDING_KEY_PREFIX${it.name}=${ascendingOf(it)}") }
}

/** Older builds stored one preset name; those and anything malformed read as nothing, never as a crash. */
internal fun parseMailSort(text: String): MailSort? {
    val trimmed = text.trim()
    return legacyPreset(trimmed) ?: parseKeyedMailSort(trimmed)
}

private fun parseKeyedMailSort(trimmed: String): MailSort? {
    val values = trimmed.lineSequence().mapNotNull { line ->
        line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() }
    }.toMap()
    val type = SortType.entries.singleOrNull { it.name == values[SORT_TYPE_KEY] } ?: return null
    val directions = SortType.entries.mapNotNull { sortType ->
        values["$SORT_ASCENDING_KEY_PREFIX${sortType.name}"]?.toBooleanStrictOrNull()?.let { sortType to it }
    }.toMap()
    return MailSort.of(type, directions)
}

private fun legacyPreset(name: String): MailSort? = when (name) {
    "NEWEST" -> MailSort.NEWEST
    "OLDEST" -> MailSort.OLDEST
    "SUBJECT" -> MailSort.SUBJECT
    "SENDER" -> MailSort.SENDER
    "UNREAD" -> MailSort.UNREAD
    "STARRED" -> MailSort.STARRED
    else -> null
}
