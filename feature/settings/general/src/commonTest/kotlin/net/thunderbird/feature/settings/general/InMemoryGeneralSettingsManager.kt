package net.thunderbird.feature.settings.general

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.thunderbird.core.common.appConfig.PlatformConfigProvider
import net.thunderbird.core.preference.GeneralSettings
import net.thunderbird.core.preference.GeneralSettingsManager

internal class InMemoryGeneralSettingsManager : GeneralSettingsManager {
    private val settings = MutableStateFlow(
        GeneralSettings(
            platformConfigProvider = object : PlatformConfigProvider {
                override val isDebug = false
            },
        ),
    )

    @Deprecated("Use getConfig()", ReplaceWith("getConfig()"))
    override fun getSettings(): GeneralSettings = settings.value

    @Deprecated("Use getConfigFlow()", ReplaceWith("getConfigFlow()"))
    override fun getSettingsFlow(): Flow<GeneralSettings> = settings

    override fun save(config: GeneralSettings) {
        settings.value = config
    }

    override fun getConfig(): GeneralSettings = settings.value

    override fun getConfigFlow(): Flow<GeneralSettings> = settings
}
