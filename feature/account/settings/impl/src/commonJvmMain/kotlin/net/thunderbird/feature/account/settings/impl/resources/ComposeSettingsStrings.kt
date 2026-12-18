package net.thunderbird.feature.account.settings.impl.resources

import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

internal class ComposeSettingsStrings : SettingsStrings {
    override fun stringResource(resourceId: StringResource): String = runBlocking { getString(resourceId) }

    override fun stringResource(resourceId: StringResource, vararg formatArgs: Any?): String = runBlocking {
        getString(resourceId, *formatArgs.map { it ?: "" }.toTypedArray())
    }
}
