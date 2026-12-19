package net.thunderbird.feature.settings.general

import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.preference.AnimationPreference
import net.thunderbird.core.preference.AppTheme
import net.thunderbird.core.preference.SubTheme

internal fun appThemeToString(theme: AppTheme) = when (theme) {
    AppTheme.LIGHT -> "light"
    AppTheme.DARK -> "dark"
    AppTheme.FOLLOW_SYSTEM -> "follow_system"
}

internal fun stringToAppTheme(theme: String?) = when (theme) {
    "light" -> AppTheme.LIGHT
    "dark" -> AppTheme.DARK
    "follow_system" -> AppTheme.FOLLOW_SYSTEM
    else -> throw IllegalArgumentException("Unknown theme: $theme")
}

internal fun subThemeToString(theme: SubTheme) = when (theme) {
    SubTheme.LIGHT -> "light"
    SubTheme.DARK -> "dark"
    SubTheme.USE_GLOBAL -> "global"
}

internal fun stringToSubTheme(theme: String?) = when (theme) {
    "light" -> SubTheme.LIGHT
    "dark" -> SubTheme.DARK
    "global" -> SubTheme.USE_GLOBAL
    else -> throw IllegalArgumentException("Unknown message theme: $theme")
}

internal fun animationPreferenceToString(pref: AnimationPreference) = when (pref) {
    AnimationPreference.ON -> "ON"
    AnimationPreference.OFF -> "OFF"
    AnimationPreference.FOLLOW_SYSTEM -> "FOLLOW_SYSTEM"
}

internal fun stringToAnimationPreference(value: String) = when (value) {
    "ON" -> AnimationPreference.ON
    "OFF" -> AnimationPreference.OFF
    "FOLLOW_SYSTEM" -> AnimationPreference.FOLLOW_SYSTEM
    else -> throw IllegalArgumentException("Unknown animation preference: $value")
}

internal fun swipeActionToString(action: SwipeAction) = when (action) {
    SwipeAction.None -> "none"
    SwipeAction.ToggleSelection -> "toggle_selection"
    SwipeAction.ToggleRead -> "toggle_read"
    SwipeAction.ToggleStar -> "toggle_star"
    SwipeAction.Archive, SwipeAction.ArchiveDisabled, SwipeAction.ArchiveSetupArchiveFolder -> "archive"
    SwipeAction.Delete -> "delete"
    SwipeAction.Spam -> "spam"
    SwipeAction.Move -> "move"
}

internal fun stringToSwipeAction(action: String) = when (action) {
    "none" -> SwipeAction.None
    "toggle_selection" -> SwipeAction.ToggleSelection
    "toggle_read" -> SwipeAction.ToggleRead
    "toggle_star" -> SwipeAction.ToggleStar
    "archive" -> SwipeAction.Archive
    "delete" -> SwipeAction.Delete
    "spam" -> SwipeAction.Spam
    "move" -> SwipeAction.Move
    else -> throw IllegalArgumentException("Unknown swipe action: $action")
}
