package net.thunderbird.app.ubuntutouch

import com.fsck.k9.mail.AuthenticationFailedException
import java.util.Collections
import java.util.WeakHashMap

/**
 * Authentication failures where no server refused the credentials: the token service or the protected storage could not
 * be reached. Thunderbird Android's token provider throws a plain IOException for these; this port's provider reports
 * them as [AuthenticationFailedException], without a cause to carry the difference, so they are remembered here.
 */
private val temporary: MutableSet<Throwable> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

internal fun AuthenticationFailedException.markTemporary(): AuthenticationFailedException = also { temporary += it }

/** Whether the account's credentials were refused, so that trying again with the same ones only risks a lock-out. */
internal fun Throwable.isAuthenticationFailure(): Boolean {
    val causes = generateSequence(this) { it.cause }.take(MAX_CAUSES).toList()
    return causes.any { it is AuthenticationFailedException } && causes.none { it in temporary }
}

private const val MAX_CAUSES = 16
