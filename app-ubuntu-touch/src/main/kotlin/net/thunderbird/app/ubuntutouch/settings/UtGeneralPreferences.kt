package net.thunderbird.app.ubuntutouch.settings

import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity

/**
 * App wide settings of the Ubuntu Touch client, kept in one small private `key=value` file.
 *
 * Only values the client really applies are stored. The theme uses Thunderbird's own [AppTheme] and the message list
 * options Thunderbird's [UiDensity] and [MessageListDateTimeFormat]. Unknown or invalid lines read as defaults.
 */
internal class UtGeneralPreferences(private val path: Path) {
    private val initial = read()
    private val mutableTheme = MutableStateFlow(initial.theme)
    private val mutableMessageList = MutableStateFlow(initial.messageList)
    val theme: StateFlow<AppTheme> = mutableTheme
    val messageList: StateFlow<UtMessageListSettings> = mutableMessageList

    @Synchronized
    fun setTheme(value: AppTheme) {
        write(value, mutableMessageList.value)
        mutableTheme.value = value
    }

    @Synchronized
    fun setMessageList(value: UtMessageListSettings) {
        write(mutableTheme.value, value)
        mutableMessageList.value = value
    }

    private fun write(theme: AppTheme, list: UtMessageListSettings) {
        val temporary = Files.createTempFile(path.toAbsolutePath().parent, ".general-", ".tmp")
        try {
            Files.writeString(
                temporary,
                "theme=${theme.name}\n" +
                    "density=${list.density.name}\n" +
                    "dateFormat=${list.dateTimeFormat.name}\n" +
                    "senderAboveSubject=${list.senderAboveSubject}\n" +
                    "showStars=${list.showStars}\n",
            )
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private class Stored(val theme: AppTheme, val messageList: UtMessageListSettings)

    private fun read(): Stored {
        val text = try {
            Files.readString(path)
        } catch (_: NoSuchFileException) {
            return Stored(AppTheme.FOLLOW_SYSTEM, UtMessageListSettings())
        }
        val values = text.lineSequence().mapNotNull { line ->
            line.substringBefore('=', "").takeIf { it.isNotEmpty() }?.let { it to line.substringAfter('=').trim() }
        }.toMap()
        val defaults = UtMessageListSettings()
        return Stored(
            theme = AppTheme.entries.firstOrNull { it.name == values["theme"] } ?: AppTheme.FOLLOW_SYSTEM,
            messageList = UtMessageListSettings(
                density = UiDensity.entries.firstOrNull { it.name == values["density"] } ?: defaults.density,
                dateTimeFormat = MessageListDateTimeFormat.entries.firstOrNull { it.name == values["dateFormat"] }
                    ?: defaults.dateTimeFormat,
                senderAboveSubject = values["senderAboveSubject"]?.toBooleanStrictOrNull()
                    ?: defaults.senderAboveSubject,
                showStars = values["showStars"]?.toBooleanStrictOrNull() ?: defaults.showStars,
            ),
        )
    }
}
