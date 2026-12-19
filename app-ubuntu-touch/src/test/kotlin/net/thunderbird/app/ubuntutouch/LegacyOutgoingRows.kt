package net.thunderbird.app.ubuntutouch

import java.io.ByteArrayOutputStream

/**
 * Leaves a row the way the retired send path did: the draft's frozen MIME in place and the old state set. The app no
 * longer writes such rows, but installs that upgrade still hold them until Thunderbird's Outbox takes them over.
 */
internal fun OutgoingMailStore.legacyFreeze(
    database: MailDatabase,
    account: UtMailAccount,
    id: String,
    state: OutgoingState = OutgoingState.QUEUED,
    uncertainAttempt: Boolean = false,
) {
    val mime = ByteArrayOutputStream().also { build(account, id).writeTo(it) }.toByteArray()
    database.execute(
        "UPDATE outgoing SET mime=?, state=?, uncertain_attempt=? WHERE id=?",
        mime,
        state.name,
        if (uncertainAttempt) 1 else 0,
        id,
    )
}

internal fun OutgoingMailStore.legacyRow(
    database: MailDatabase,
    account: UtMailAccount,
    seed: ResponseSeed = ResponseSeed(to = "recipient@example.invalid", subject = "Fixture", body = "Body"),
    state: OutgoingState = OutgoingState.QUEUED,
    uncertainAttempt: Boolean = false,
): OutgoingMail {
    val draft = create(account.id, seed)
    legacyFreeze(database, account, draft.id, state, uncertainAttempt)
    return get(account.id, draft.id)
}
