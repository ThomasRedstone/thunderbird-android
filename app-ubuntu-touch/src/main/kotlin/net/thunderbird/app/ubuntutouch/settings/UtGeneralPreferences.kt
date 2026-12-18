package net.thunderbird.app.ubuntutouch.settings

import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_LOCK_SCREEN_NOTIFICATION_VISIBILITY

/**
 * App wide settings of the Ubuntu Touch client, kept in one small private file.
 *
 * Only values the client really applies are stored. The theme uses Thunderbird's own [AppTheme] and the
 * notification privacy uses Thunderbird's own [LockScreenNotificationVisibility], with Thunderbird's default
 * (account name and count only).
 */
internal class UtGeneralPreferences(private val path: Path) {
    private val values = readValues()
    private val mutableTheme = MutableStateFlow(
        AppTheme.entries.firstOrNull { it.name == values[THEME_KEY] } ?: AppTheme.FOLLOW_SYSTEM,
    )
    private val mutableLockScreen = MutableStateFlow(
        LockScreenNotificationVisibility.entries.firstOrNull { it.name == values[LOCK_SCREEN_KEY] }
            ?: NOTIFICATION_PREFERENCE_DEFAULT_LOCK_SCREEN_NOTIFICATION_VISIBILITY,
    )
    val theme: StateFlow<AppTheme> = mutableTheme

    /** What new-mail notifications may show on the lock screen. */
    val lockScreenNotificationVisibility: StateFlow<LockScreenNotificationVisibility> = mutableLockScreen

    @Synchronized
    fun setTheme(value: AppTheme) {
        write(THEME_KEY, value.name)
        mutableTheme.value = value
    }

    @Synchronized
    fun setLockScreenNotificationVisibility(value: LockScreenNotificationVisibility) {
        write(LOCK_SCREEN_KEY, value.name)
        mutableLockScreen.value = value
    }

    private fun write(key: String, value: String) {
        val updated = values + (key to value)
        val temporary = Files.createTempFile(path.toAbsolutePath().parent, ".general-", ".tmp")
        try {
            Files.writeString(temporary, updated.entries.joinToString("") { "${it.key}=${it.value}\n" })
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            values[key] = value
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readValues(): MutableMap<String, String> {
        val text = try {
            Files.readString(path)
        } catch (_: NoSuchFileException) {
            return linkedMapOf()
        }
        return text.lineSequence().mapNotNull { line ->
            line.substringBefore('=', "").takeIf { it.isNotEmpty() && '=' in line }
                ?.let { it to line.substringAfter('=').trim() }
        }.toMap(linkedMapOf())
    }

    private companion object {
        const val THEME_KEY = "theme"
        const val LOCK_SCREEN_KEY = "lockScreenNotificationVisibility"
    }
}
