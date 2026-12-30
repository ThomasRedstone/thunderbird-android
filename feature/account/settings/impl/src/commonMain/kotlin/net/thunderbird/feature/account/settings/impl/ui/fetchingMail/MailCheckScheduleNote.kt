package net.thunderbird.feature.account.settings.impl.ui.fetchingMail

/**
 * What a platform has to say about when the check frequency applies, shown with the choice. A platform that checks in
 * the background, as Android does, binds none.
 */
fun interface MailCheckScheduleNote {
    fun description(): String
}
