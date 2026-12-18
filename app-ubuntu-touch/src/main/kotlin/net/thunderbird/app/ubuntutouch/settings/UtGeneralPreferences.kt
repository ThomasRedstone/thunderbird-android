package net.thunderbird.app.ubuntutouch.settings

import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.thunderbird.core.preference.AppTheme

/**
 * App wide settings of the Ubuntu Touch client, kept in one small private file.
 *
 * Only values the client really applies are stored. The theme uses Thunderbird's own [AppTheme].
 */
internal class UtGeneralPreferences(private val path: Path) {
    private val mutableTheme = MutableStateFlow(readTheme())
    val theme: StateFlow<AppTheme> = mutableTheme

    @Synchronized
    fun setTheme(value: AppTheme) {
        val temporary = Files.createTempFile(path.toAbsolutePath().parent, ".general-", ".tmp")
        try {
            Files.writeString(temporary, "theme=${value.name}\n")
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        mutableTheme.value = value
    }

    private fun readTheme(): AppTheme {
        val text = try {
            Files.readString(path)
        } catch (_: NoSuchFileException) {
            return AppTheme.FOLLOW_SYSTEM
        }
        val name = text.lineSequence().firstOrNull { it.startsWith("theme=") }?.removePrefix("theme=")?.trim()
        return AppTheme.entries.firstOrNull { it.name == name } ?: AppTheme.FOLLOW_SYSTEM
    }
}
