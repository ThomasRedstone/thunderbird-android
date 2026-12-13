package com.fsck.k9.message.html

/**
 * Labels for the inline header block shown above a forwarded or attached message.
 */
interface MessageHeaderLabels {
    fun messageHeaderFrom(): String
    fun messageHeaderTo(): String
    fun messageHeaderCc(): String
    fun messageHeaderDate(): String
    fun messageHeaderSubject(): String
    fun noSubject(): String
}
