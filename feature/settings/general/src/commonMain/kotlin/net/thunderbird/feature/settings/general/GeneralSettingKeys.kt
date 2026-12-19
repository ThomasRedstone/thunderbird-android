package net.thunderbird.feature.settings.general

/**
 * The preference keys of Thunderbird's general settings screen (`general_settings.xml`) that map straight onto
 * [net.thunderbird.core.preference.GeneralSettings], and the value ids their choices are stored under.
 */
object GeneralSettingKeys {
    const val LANGUAGE = "language"
    const val THEME = "theme"
    const val FIXED_MESSAGE_VIEW_THEME = "fixed_message_view_theme"
    const val MESSAGE_VIEW_THEME = "messageViewTheme"
    const val MESSAGE_COMPOSE_THEME = "message_compose_theme"
    const val ANIMATIONS = "animations"

    const val DRAWER_EXPAND_ALL_FOLDER = "drawerExpandAllFolder"
    const val SHOW_UNIFIED_INBOX = "show_unified_inbox"
    const val SHOW_STARRED_COUNT = "show_starred_count"

    const val MESSAGE_LIST_DENSITY = "message_list_density"
    const val MESSAGE_LIST_PREVIEW_LINES = "messagelist_preview_lines"
    const val MESSAGE_LIST_DATE_TIME_FORMAT = "message_list_date_time_format"
    const val MESSAGE_LIST_STARS = "messagelist_stars"
    const val MESSAGE_LIST_SHOW_CORRESPONDENT_NAMES = "messagelist_show_correspondent_names"
    const val MESSAGE_LIST_SENDER_ABOVE_SUBJECT = "messagelist_sender_above_subject"
    const val MESSAGE_LIST_SHOW_CONTACT_NAME = "messagelist_show_contact_name"
    const val MESSAGE_LIST_CHANGE_CONTACT_NAME_COLOR = "messagelist_change_contact_name_color"
    const val MESSAGE_LIST_CONTACT_NAME_COLOR = "messagelist_contact_name_color"
    const val MESSAGE_LIST_SHOW_CONTACT_PICTURE = "messagelist_show_contact_picture"
    const val MESSAGE_LIST_COLORIZE_MISSING_CONTACT_PICTURES = "messagelist_colorize_missing_contact_pictures"
    const val MESSAGE_LIST_BACKGROUND_AS_UNREAD_INDICATOR = "messagelist_background_as_unread_indicator"
    const val THREADED_VIEW = "threaded_view"
    const val SHOW_COMPOSE_BUTTON = "show_compose_button"
    const val SPLIT_VIEW_MODE = "splitview_mode"

    const val MESSAGE_VIEW_FIXED_WIDTH_FONT = "messageview_fixedwidth_font"
    const val MESSAGE_VIEW_AUTOFIT_WIDTH = "messageview_autofit_width"
    const val MESSAGE_VIEW_BODY_CONTENT_TYPE = "messageview_body_content_type"
    const val MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS = "messageview_visible_refile_actions"

    const val VOLUME_NAVIGATION = "volume_navigation"
    const val POST_REMOVE_NAVIGATION = "post_remove_navigation"
    const val POST_MARK_AS_UNREAD_NAVIGATION = "post_mark_as_unread_navigation"
    const val CONFIRM_ACTIONS = "confirm_actions"
    const val SWIPE_ACTION_RIGHT = "swipe_action_right"
    const val SWIPE_ACTION_LEFT = "swipe_action_left"

    const val QUIET_TIME_ENABLED = "quiet_time_enabled"
    const val DISABLE_NOTIFICATIONS_DURING_QUIET_TIME = "disable_notifications_during_quiet_time"
    const val QUIET_TIME_STARTS = "quiet_time_starts"
    const val QUIET_TIME_ENDS = "quiet_time_ends"
    const val LOCK_SCREEN_NOTIFICATION_VISIBILITY = "lock_screen_notification_visibility"
    const val NOTIFICATION_QUICK_DELETE = "notification_quick_delete"
    const val NOTIFICATION_SUMMARY_DELETE = "notification_summary_delete"
    const val NOTIFICATION_SHOW_CONTACT_PICTURE = "notification_show_contact_picture"

    const val BACKGROUND_OPS = "background_ops"

    const val PRIVACY_HIDE_USER_AGENT = "privacy_hide_useragent"
    const val PRIVACY_HIDE_TIME_ZONE = "privacy_hide_timezone"
    const val PRIVACY_INCOGNITO_KEYBOARD = "privacy_incognito_keyboard"

    const val DEBUG_LOGGING = "debug_logging"
    const val SYNC_DEBUG_LOGGING = "sync_debug_logging"
    const val SENSITIVE_LOGGING = "sensitive_logging"

    /** Values of the [CONFIRM_ACTIONS] set. */
    object ConfirmAction {
        const val DELETE = "delete"
        const val DELETE_STARRED = "delete_starred"
        const val DELETE_FROM_NOTIFICATION = "delete_notif"
        const val SPAM = "spam"
        const val DISCARD = "discard"
        const val MARK_ALL_READ = "mark_all_read"
    }

    /** Values of the [MESSAGE_VIEW_VISIBLE_REFILE_ACTIONS] set. */
    object RefileAction {
        const val DELETE = "delete"
        const val ARCHIVE = "archive"
        const val MOVE = "move"
        const val COPY = "copy"
        const val SPAM = "spam"
    }
}
