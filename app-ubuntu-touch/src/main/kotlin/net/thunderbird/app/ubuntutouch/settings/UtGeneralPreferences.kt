package net.thunderbird.app.ubuntutouch.settings

import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions
import net.thunderbird.core.common.contact.ContactLookup
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.LockScreenNotificationVisibility
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.core.preference.interaction.PostRemoveNavigation
import net.thunderbird.core.preference.notification.NOTIFICATION_PREFERENCE_DEFAULT_LOCK_SCREEN_NOTIFICATION_VISIBILITY
import net.thunderbird.feature.mail.message.reader.api.domain.ReaderRefileVisibility

/**
 * App wide settings of the Ubuntu Touch client, kept in one small private `key=value` file.
 *
 * Only values the client really applies are stored, each as Thunderbird's own type: [AppTheme], the message list
 * options [UiDensity] and [MessageListDateTimeFormat], the drawer options ([UtDrawerSettings]), and the notification
 * privacy [LockScreenNotificationVisibility] with Thunderbird's default (account name and count only). Unknown or
 * invalid lines read as defaults, and keys this version does not know are kept when writing.
 */
internal class UtGeneralPreferences(private val path: Path) {
    private val values = readValues()

    init {
        migrateLegacyKeys()
    }

    private val mutableTheme = MutableStateFlow(
        AppTheme.entries.firstOrNull { it.name == values[THEME_KEY] } ?: AppTheme.FOLLOW_SYSTEM,
    )
    private val mutableMessageList = MutableStateFlow(readMessageList())
    private val mutableDrawer = MutableStateFlow(readDrawer(values))
    private val mutableLockScreen = MutableStateFlow(
        LockScreenNotificationVisibility.entries.firstOrNull { it.name == values[LOCK_SCREEN_KEY] }
            ?: NOTIFICATION_PREFERENCE_DEFAULT_LOCK_SCREEN_NOTIFICATION_VISIBILITY,
    )
    private val mutableQuietTime = MutableStateFlow(readQuietTime(values))
    private val mutablePrivacy = MutableStateFlow(readPrivacy(values))
    val theme: StateFlow<AppTheme> = mutableTheme

    val messageList: StateFlow<UtMessageListSettings> = mutableMessageList

    /** The navigation drawer options: unified inbox, starred counts and expanded folders. */
    val drawer: StateFlow<UtDrawerSettings> = mutableDrawer

    /** Thunderbird's Quiet Time: a window in which notifications are off (or only silenced). */
    val quietTime: StateFlow<UtQuietTime> = mutableQuietTime

    /** Thunderbird's privacy settings that outgoing messages honour. */
    val privacy: StateFlow<UtPrivacySettings> = mutablePrivacy

    /** What new-mail notifications may show on the lock screen. */
    val lockScreenNotificationVisibility: StateFlow<LockScreenNotificationVisibility> = mutableLockScreen

    @Synchronized
    fun setTheme(value: AppTheme) {
        write(mapOf(THEME_KEY to value.name))
        mutableTheme.value = value
    }

    @Synchronized
    fun setMessageList(value: UtMessageListSettings) {
        write(
            mapOf(
                DENSITY_KEY to value.density.name,
                DATE_FORMAT_KEY to value.dateTimeFormat.name,
                SENDER_ABOVE_SUBJECT_KEY to value.senderAboveSubject.toString(),
                SHOW_STARS_KEY to value.showStars.toString(),
                THREADED_VIEW_KEY to value.groupConversations.toString(),
                CONFIRM_DELETE_KEY to value.confirmDelete.toString(),
                CONFIRM_DELETE_STARRED_KEY to value.confirmDeleteStarred.toString(),
                PREVIEW_LINES_KEY to value.previewLines.toString(),
                SHOW_CORRESPONDENT_NAMES_KEY to value.showCorrespondentNames.toString(),
                SHOW_CONTACT_NAMES_KEY to value.showContactNames.toString(),
                SHOW_CONTACT_PICTURES_KEY to value.showContactPictures.toString(),
                BACKGROUND_UNREAD_KEY to value.backgroundAsUnreadIndicator.toString(),
                FIXED_WIDTH_FONT_KEY to value.fixedWidthFont.toString(),
                CONFIRM_SPAM_KEY to value.confirmSpam.toString(),
                CONFIRM_MARK_ALL_READ_KEY to value.confirmMarkAllRead.toString(),
                SWIPE_RIGHT_KEY to value.swipeActions.rightAction.name,
                SWIPE_LEFT_KEY to value.swipeActions.leftAction.name,
                POST_REMOVE_KEY to value.postRemoveNavigation.name,
                REFILE_DELETE_KEY to value.refileVisibility.delete.toString(),
                REFILE_ARCHIVE_KEY to value.refileVisibility.archive.toString(),
                REFILE_MOVE_KEY to value.refileVisibility.move.toString(),
            ),
        )
        mutableMessageList.value = value.copy(contacts = mutableMessageList.value.contacts)
    }

    @Synchronized
    fun setPrivacy(value: UtPrivacySettings) {
        write(
            mapOf(
                HIDE_USER_AGENT_KEY to value.hideUserAgent.toString(),
                HIDE_TIME_ZONE_KEY to value.hideTimeZone.toString(),
            ),
        )
        mutablePrivacy.value = value
    }

    /**
     * Gives the list and reader the phone address book to read contact names and pictures from. Not a stored setting:
     * every new [lookup] republishes [messageList], so rows already on screen pick up contacts as they load.
     */
    @Synchronized
    fun attachContacts(lookup: ContactLookup?) {
        mutableMessageList.value = mutableMessageList.value.copy(contacts = lookup)
    }

    @Synchronized
    fun setDrawer(value: UtDrawerSettings) {
        write(
            mapOf(
                SHOW_UNIFIED_INBOX_KEY to value.showUnifiedInbox.toString(),
                SHOW_STARRED_COUNT_KEY to value.showStarredCount.toString(),
                DRAWER_EXPAND_ALL_FOLDER_KEY to value.expandAllFolders.toString(),
            ),
        )
        mutableDrawer.value = value
    }

    @Synchronized
    fun setLockScreenNotificationVisibility(value: LockScreenNotificationVisibility) {
        write(mapOf(LOCK_SCREEN_KEY to value.name))
        mutableLockScreen.value = value
    }

    @Synchronized
    fun setQuietTime(value: UtQuietTime) {
        write(
            mapOf(
                QUIET_TIME_ENABLED_KEY to value.enabled.toString(),
                QUIET_TIME_STARTS_KEY to value.starts,
                QUIET_TIME_ENDS_KEY to value.ends,
                QUIET_TIME_NOTIFICATIONS_KEY to value.notificationsDuring.toString(),
            ),
        )
        mutableQuietTime.value = value
    }

    /**
     * One-off: earlier versions stored the message list options under their own names. Their meaning is Thunderbird's,
     * so they move to its keys. A value already under the new key wins; the old key is dropped either way.
     */
    private fun migrateLegacyKeys() {
        val stale = LEGACY_KEYS.filterKeys { it in values }
        if (stale.isEmpty()) return
        val moved = stale.filterValues { it !in values }.mapValues { (old, _) -> values.getValue(old) }
        write(moved.mapKeys { (old, _) -> stale.getValue(old) }, remove = stale.keys)
    }

    private fun write(changes: Map<String, String>, remove: Set<String> = emptySet()) {
        val updated = values.filterKeys { it !in remove } + changes
        val temporary = Files.createTempFile(path.toAbsolutePath().parent, ".general-", ".tmp")
        try {
            Files.writeString(temporary, updated.entries.joinToString("") { "${it.key}=${it.value}\n" })
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            values.keys.removeAll(remove)
            values.putAll(changes)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readMessageList(): UtMessageListSettings {
        val defaults = UtMessageListSettings()
        return UtMessageListSettings(
            density = UiDensity.entries.firstOrNull { it.name == values[DENSITY_KEY] } ?: defaults.density,
            dateTimeFormat = MessageListDateTimeFormat.entries.firstOrNull { it.name == values[DATE_FORMAT_KEY] }
                ?: defaults.dateTimeFormat,
            senderAboveSubject = values[SENDER_ABOVE_SUBJECT_KEY]?.toBooleanStrictOrNull()
                ?: defaults.senderAboveSubject,
            showStars = values[SHOW_STARS_KEY]?.toBooleanStrictOrNull() ?: defaults.showStars,
            groupConversations = values[THREADED_VIEW_KEY]?.toBooleanStrictOrNull() ?: defaults.groupConversations,
            confirmDelete = values[CONFIRM_DELETE_KEY]?.toBooleanStrictOrNull() ?: defaults.confirmDelete,
            confirmDeleteStarred = values[CONFIRM_DELETE_STARRED_KEY]?.toBooleanStrictOrNull()
                ?: defaults.confirmDeleteStarred,
            previewLines = values[PREVIEW_LINES_KEY]?.toIntOrNull()?.takeIf { it in PREVIEW_LINES_RANGE }
                ?: defaults.previewLines,
            showCorrespondentNames = values[SHOW_CORRESPONDENT_NAMES_KEY]?.toBooleanStrictOrNull()
                ?: defaults.showCorrespondentNames,
            showContactNames = values.flag(SHOW_CONTACT_NAMES_KEY, defaults.showContactNames),
            showContactPictures = values.flag(SHOW_CONTACT_PICTURES_KEY, defaults.showContactPictures),
            backgroundAsUnreadIndicator = values[BACKGROUND_UNREAD_KEY]?.toBooleanStrictOrNull()
                ?: defaults.backgroundAsUnreadIndicator,
            fixedWidthFont = values[FIXED_WIDTH_FONT_KEY]?.toBooleanStrictOrNull() ?: defaults.fixedWidthFont,
            confirmSpam = values[CONFIRM_SPAM_KEY]?.toBooleanStrictOrNull() ?: defaults.confirmSpam,
            confirmMarkAllRead = values[CONFIRM_MARK_ALL_READ_KEY]?.toBooleanStrictOrNull()
                ?: defaults.confirmMarkAllRead,
            swipeActions = SwipeActions(
                leftAction = values.swipe(SWIPE_LEFT_KEY, defaults.swipeActions.leftAction),
                rightAction = values.swipe(SWIPE_RIGHT_KEY, defaults.swipeActions.rightAction),
            ),
            postRemoveNavigation = PostRemoveNavigation.entries.firstOrNull { it.name == values[POST_REMOVE_KEY] }
                ?: defaults.postRemoveNavigation,
            refileVisibility = ReaderRefileVisibility(
                delete = values.flag(REFILE_DELETE_KEY, defaults.refileVisibility.delete),
                archive = values.flag(REFILE_ARCHIVE_KEY, defaults.refileVisibility.archive),
                move = values.flag(REFILE_MOVE_KEY, defaults.refileVisibility.move),
            ),
        )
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
        const val QUIET_TIME_ENABLED_KEY = "quietTimeEnabled"
        const val QUIET_TIME_STARTS_KEY = "quietTimeStarts"
        const val QUIET_TIME_ENDS_KEY = "quietTimeEnds"
        const val QUIET_TIME_NOTIFICATIONS_KEY = "notificationDuringQuietTimeEnabled"
        val TIME = Regex("""([01]?\d|2[0-3]):[0-5]\d""")
        const val DENSITY_KEY = "messageListDensity"
        const val DATE_FORMAT_KEY = "messageListDateTimeFormat"
        const val SENDER_ABOVE_SUBJECT_KEY = "messageListSenderAboveSubject"
        const val SHOW_STARS_KEY = "messageListStars"
        const val PREVIEW_LINES_KEY = "messageListPreviewLines"
        const val SHOW_CORRESPONDENT_NAMES_KEY = "messageListShowCorrespondentNames"

        // Thunderbird's own keys (DisplayMessageListSettingKey).
        const val SHOW_CONTACT_NAMES_KEY = "showContactName"
        const val SHOW_CONTACT_PICTURES_KEY = "showContactPicture"
        const val BACKGROUND_UNREAD_KEY = "messageListBackgroundAsUnreadIndicator"

        // The shared screen offers 0 to 6 preview lines, as Thunderbird does.
        val PREVIEW_LINES_RANGE = 0..6

        // The Ubuntu Touch keys of earlier versions, renamed to Thunderbird's own by [migrateLegacyKeys].
        val LEGACY_KEYS = mapOf(
            "density" to DENSITY_KEY,
            "dateFormat" to DATE_FORMAT_KEY,
            "senderAboveSubject" to SENDER_ABOVE_SUBJECT_KEY,
            "showStars" to SHOW_STARS_KEY,
        )

        // Thunderbird's own preference keys (DisplayInboxSettingKey, InteractionSettingKey).
        const val THREADED_VIEW_KEY = "isThreadedViewEnabled"
        const val CONFIRM_DELETE_KEY = "confirmDelete"
        const val CONFIRM_DELETE_STARRED_KEY = "confirmDeleteStarred"
        const val FIXED_WIDTH_FONT_KEY = "messageViewFixedWidthFont"
        const val CONFIRM_SPAM_KEY = "confirmSpam"
        const val CONFIRM_MARK_ALL_READ_KEY = "confirmMarkAllRead"
        const val SWIPE_RIGHT_KEY = "swipeActionRight"
        const val SWIPE_LEFT_KEY = "swipeActionLeft"
        const val POST_REMOVE_KEY = "messageViewPostRemoveNavigation"
        const val REFILE_DELETE_KEY = "messageViewDeleteActionVisible"
        const val REFILE_ARCHIVE_KEY = "messageViewArchiveActionVisible"
        const val REFILE_MOVE_KEY = "messageViewMoveActionVisible"
        const val HIDE_USER_AGENT_KEY = "hideUserAgent"
        const val HIDE_TIME_ZONE_KEY = "hideTimeZone"
        const val SHOW_UNIFIED_INBOX_KEY = "showUnifiedInbox"
        const val SHOW_STARRED_COUNT_KEY = "showStarredCount"
        const val DRAWER_EXPAND_ALL_FOLDER_KEY = "drawerExpandAllFolder"

        /** Unreadable times read as Thunderbird's defaults, so a hand-edited file cannot break the notifier. */
        fun readQuietTime(values: Map<String, String>): UtQuietTime {
            val defaults = UtQuietTime()
            fun time(key: String, default: String) = values[key]?.takeIf { TIME.matches(it) } ?: default
            return UtQuietTime(
                enabled = values[QUIET_TIME_ENABLED_KEY]?.toBooleanStrictOrNull() ?: defaults.enabled,
                starts = time(QUIET_TIME_STARTS_KEY, defaults.starts),
                ends = time(QUIET_TIME_ENDS_KEY, defaults.ends),
                notificationsDuring = values[QUIET_TIME_NOTIFICATIONS_KEY]?.toBooleanStrictOrNull()
                    ?: defaults.notificationsDuring,
            )
        }

        fun readPrivacy(values: Map<String, String>) = UtPrivacySettings(
            hideUserAgent = values.flag(HIDE_USER_AGENT_KEY, false),
            hideTimeZone = values.flag(HIDE_TIME_ZONE_KEY, false),
        )

        fun readDrawer(values: Map<String, String>): UtDrawerSettings {
            val defaults = UtDrawerSettings()
            return UtDrawerSettings(
                showUnifiedInbox = values[SHOW_UNIFIED_INBOX_KEY]?.toBooleanStrictOrNull() ?: defaults.showUnifiedInbox,
                showStarredCount = values[SHOW_STARRED_COUNT_KEY]?.toBooleanStrictOrNull() ?: defaults.showStarredCount,
                expandAllFolders = values[DRAWER_EXPAND_ALL_FOLDER_KEY]?.toBooleanStrictOrNull()
                    ?: defaults.expandAllFolders,
            )
        }
    }
}

private fun Map<String, String>.swipe(key: String, default: SwipeAction): SwipeAction =
    SwipeAction.entries.firstOrNull { it.name == this[key] } ?: default

private fun Map<String, String>.flag(key: String, default: Boolean): Boolean =
    this[key]?.toBooleanStrictOrNull() ?: default
