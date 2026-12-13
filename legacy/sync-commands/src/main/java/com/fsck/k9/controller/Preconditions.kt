@file:JvmName("Preconditions")

package com.fsck.k9.controller

/**
 * Supplies the prefix that marks a message UID as local-only. The host (Android DI, desktop shell) must set this
 * before creating commands that carry UIDs.
 */
@Volatile
var localMessageUidPrefixProvider: () -> String = {
    error("localMessageUidPrefixProvider has not been set")
}


fun <T : Any> requireNotNull(value: T?) {
    kotlin.requireNotNull(value)
}

fun requireValidUids(uidMap: Map<String?, String?>?) {
    kotlin.requireNotNull(uidMap)
    for ((sourceUid, destinationUid) in uidMap) {
        requireNotLocalUid(sourceUid)
        kotlin.requireNotNull(destinationUid)
    }
}

fun requireValidUids(uids: List<String?>?) {
    kotlin.requireNotNull(uids)
    for (uid in uids) {
        requireNotLocalUid(uid)
    }
}

private fun requireNotLocalUid(uid: String?) {
    kotlin.requireNotNull(uid)
    val localMessageUidPrefix = localMessageUidPrefixProvider()
    require(!uid.startsWith(localMessageUidPrefix)) { "Local UID found: $uid" }
}
