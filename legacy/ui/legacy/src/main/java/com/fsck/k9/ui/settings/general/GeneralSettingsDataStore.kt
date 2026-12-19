package com.fsck.k9.ui.settings.general

import androidx.preference.PreferenceDataStore
import app.k9mail.feature.telemetry.api.TelemetryManager
import com.fsck.k9.K9
import com.fsck.k9.job.K9JobManager
import com.fsck.k9.ui.base.AppLanguageManager
import net.thunderbird.core.preference.BackgroundOps
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.update
import net.thunderbird.feature.settings.general.GeneralSettingKeys
import net.thunderbird.feature.settings.general.GeneralSettingsPreferenceMapping

/**
 * The preference data store of the general settings screen.
 *
 * The keys that map onto [net.thunderbird.core.preference.GeneralSettings] are handled by the shared
 * [GeneralSettingsPreferenceMapping]. What stays here reaches beyond that: the language, telemetry, the font sizes in
 * [K9], and the background sync setting that reschedules jobs.
 */
class GeneralSettingsDataStore(
    private val jobManager: K9JobManager,
    private val appLanguageManager: AppLanguageManager,
    private val generalSettingsManager: GeneralSettingsManager,
    private val telemetryManager: TelemetryManager,
) : PreferenceDataStore() {
    private val mapping = GeneralSettingsPreferenceMapping(generalSettingsManager)

    override fun getBoolean(key: String, defValue: Boolean): Boolean {
        return mapping.getBoolean(key) ?: when (key) {
            "enable_telemetry" -> K9.isTelemetryEnabled
            else -> defValue
        }
    }

    override fun putBoolean(key: String, value: Boolean) {
        // The general settings manager saves what the mapping changes, so only the other keys save settings.
        if (mapping.putBoolean(key, value)) return

        when (key) {
            "enable_telemetry" -> setTelemetryEnabled(value)
            else -> return
        }

        saveSettings()
    }

    override fun getInt(key: String?, defValue: Int): Int {
        if (key == null) return defValue
        return mapping.getInt(key) ?: when (key) {
            "message_view_content_font_slider" -> K9.fontSizes.messageViewContentAsPercent
            else -> defValue
        }
    }

    override fun putInt(key: String?, value: Int) {
        if (key == null) return
        if (mapping.putInt(key, value)) return

        when (key) {
            "message_view_content_font_slider" -> K9.fontSizes.messageViewContentAsPercent = value
            else -> return
        }

        saveSettings()
    }

    @Suppress("CyclomaticComplexMethod")
    override fun getString(key: String, defValue: String?): String? {
        return when (key) {
            GeneralSettingKeys.LANGUAGE -> appLanguageManager.getAppLanguage()
            GeneralSettingKeys.BACKGROUND_OPS -> generalSettingsManager.getConfig().network.backgroundOps.name
            "message_list_subject_font" -> K9.fontSizes.messageListSubject.toString()
            "message_list_sender_font" -> K9.fontSizes.messageListSender.toString()
            "message_list_date_font" -> K9.fontSizes.messageListDate.toString()
            "message_list_preview_font" -> K9.fontSizes.messageListPreview.toString()
            "message_view_account_name_font" -> K9.fontSizes.messageViewAccountName.toString()
            "message_view_sender_font" -> K9.fontSizes.messageViewSender.toString()
            "message_view_recipients_font" -> K9.fontSizes.messageViewRecipients.toString()
            "message_view_subject_font" -> K9.fontSizes.messageViewSubject.toString()
            "message_view_date_font" -> K9.fontSizes.messageViewDate.toString()
            "message_compose_input_font" -> K9.fontSizes.messageComposeInput.toString()
            else -> mapping.getString(key) ?: defValue
        }
    }

    @Suppress("CyclomaticComplexMethod")
    override fun putString(key: String, value: String?) {
        if (value == null) return

        when (key) {
            GeneralSettingKeys.LANGUAGE -> {
                appLanguageManager.setAppLanguage(value)
                return
            }

            GeneralSettingKeys.BACKGROUND_OPS -> {
                setBackgroundOps(value)
                return
            }

            "message_list_subject_font" -> K9.fontSizes.messageListSubject = value.toInt()
            "message_list_sender_font" -> K9.fontSizes.messageListSender = value.toInt()
            "message_list_date_font" -> K9.fontSizes.messageListDate = value.toInt()
            "message_list_preview_font" -> K9.fontSizes.messageListPreview = value.toInt()
            "message_view_account_name_font" -> K9.fontSizes.messageViewAccountName = value.toInt()
            "message_view_sender_font" -> K9.fontSizes.messageViewSender = value.toInt()
            "message_view_recipients_font" -> K9.fontSizes.messageViewRecipients = value.toInt()
            "message_view_subject_font" -> K9.fontSizes.messageViewSubject = value.toInt()
            "message_view_date_font" -> K9.fontSizes.messageViewDate = value.toInt()
            "message_compose_input_font" -> K9.fontSizes.messageComposeInput = value.toInt()
            else -> {
                mapping.putString(key, value)
                return
            }
        }

        saveSettings()
    }

    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? {
        return mapping.getStringSet(key) ?: defValues
    }

    override fun putStringSet(key: String, values: MutableSet<String>?) {
        mapping.putStringSet(key, values ?: emptySet())
    }

    private fun saveSettings() {
        K9.saveSettingsAsync()
    }

    private fun setBackgroundOps(value: String) {
        val newBackgroundOps = BackgroundOps.valueOf(value)
        if (newBackgroundOps != generalSettingsManager.getConfig().network.backgroundOps) {
            generalSettingsManager.update { settings ->
                settings.copy(network = settings.network.copy(backgroundOps = newBackgroundOps))
            }
            jobManager.scheduleAllMailJobs()
        }
    }

    private fun setTelemetryEnabled(enable: Boolean) {
        K9.isTelemetryEnabled = enable
        telemetryManager.setEnabled(enable)
    }
}
