package app.k9mail.feature.account.setup.ui.options.sync

/**
 * What a platform has to say about when the check frequency applies, shown under the choice. A platform that checks in
 * the background, as Android does, provides none.
 */
fun interface CheckFrequencyNote {
    fun description(): String
}
