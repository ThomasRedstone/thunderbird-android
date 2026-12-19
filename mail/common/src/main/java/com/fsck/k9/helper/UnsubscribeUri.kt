package com.fsck.k9.helper

import java.net.URI

sealed interface UnsubscribeUri {
    val uri: URI
}

data class MailtoUnsubscribeUri(override val uri: URI) : UnsubscribeUri
data class HttpsUnsubscribeUri(override val uri: URI) : UnsubscribeUri
