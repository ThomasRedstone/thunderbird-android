package net.thunderbird.feature.account.settings.impl.resources

import org.jetbrains.compose.resources.StringResource

/**
 * Resolves Compose Multiplatform string resources to plain strings outside of composition.
 *
 * Replaces the Android specific `StringsResourceManager`, which works on Android resource ids.
 */
internal interface SettingsStrings {
    fun stringResource(resourceId: StringResource): String

    fun stringResource(resourceId: StringResource, vararg formatArgs: Any?): String
}
