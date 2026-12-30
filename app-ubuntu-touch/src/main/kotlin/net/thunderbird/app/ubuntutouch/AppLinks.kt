package net.thunderbird.app.ubuntutouch

import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory

/**
 * Where a link into the app points. The two sources are a `mailto:` link (Lomiri's url-dispatcher, which launches the
 * app with the link or hands it to the running one) and the app's own [APP_LINK_SCHEME] links that notification cards
 * carry as their tap action.
 */
internal sealed interface AppLink {
    /** A `mailto:` link: a new draft with these fields, which the user reviews and sends. */
    data class Compose(val seed: ResponseSeed) : AppLink {
        override fun toString(): String = "AppLink.Compose(redacted)"
    }

    /** The account's inbox: new mail. */
    data class Inbox(val account: AccountId) : AppLink

    /** The account's Outbox, which lists what could not be sent: a send failure. */
    data class Outbox(val account: AccountId) : AppLink

    /** The account's incoming or outgoing server settings: an authentication or certificate failure. */
    data class ServerSettings(val account: AccountId, val outgoing: Boolean) : AppLink
}

/** What the app does for a link, as plain data so the mapping can be tested without the UI. */
internal sealed interface LinkAction {
    data class NewMessage(val seed: ResponseSeed) : LinkAction {
        override fun toString(): String = "LinkAction.NewMessage(redacted)"
    }

    data class ShowInbox(val account: AccountId) : LinkAction
    data class ShowOutbox(val account: AccountId) : LinkAction
    data class ShowServerSettings(val account: AccountId, val outgoing: Boolean) : LinkAction
}

internal fun AppLink.toAction(): LinkAction = when (this) {
    is AppLink.Compose -> LinkAction.NewMessage(seed)
    is AppLink.Inbox -> LinkAction.ShowInbox(account)
    is AppLink.Outbox -> LinkAction.ShowOutbox(account)
    is AppLink.ServerSettings -> LinkAction.ShowServerSettings(account, outgoing)
}

/** The URL scheme the app registers with the url-dispatcher for its own notification links (package name). */
internal const val APP_LINK_SCHEME = "mail-demo"

private const val INBOX = "inbox"
private const val OUTBOX = "outbox"
private const val SETTINGS = "settings"
private const val INCOMING = "incoming"
private const val OUTGOING = "outgoing"

/** The tap action of a notification card for this link; [parseAppLink] reads it back. Null for `mailto:`. */
internal fun AppLink.toUrl(): String? = when (this) {
    is AppLink.Compose -> null
    is AppLink.Inbox -> "$APP_LINK_SCHEME://$INBOX/$account"
    is AppLink.Outbox -> "$APP_LINK_SCHEME://$OUTBOX/$account"
    is AppLink.ServerSettings -> "$APP_LINK_SCHEME://$SETTINGS/$account/${if (outgoing) OUTGOING else INCOMING}"
}

/** A link from the url-dispatcher or a launch argument; anything that is not ours or not well formed is null. */
internal fun parseAppLink(raw: String): AppLink? {
    val link = raw.trim()
    return if (link.startsWith("mailto:", ignoreCase = true)) {
        parseMailto(link)?.let(AppLink::Compose)
    } else {
        parseOwnLink(link)
    }
}

private fun parseOwnLink(link: String): AppLink? {
    val uri = runCatching { URI(link) }.getOrNull() ?: return null
    val ours = APP_LINK_SCHEME.equals(uri.scheme, ignoreCase = true) && uri.rawQuery == null && uri.rawFragment == null
    val parts = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
    val account = parts.firstOrNull()?.let { runCatching { AccountIdFactory.of(it) }.getOrNull() }
    return if (ours && account != null) linkTo(uri.host, account, parts.drop(1)) else null
}

private fun linkTo(kind: String?, account: AccountId, rest: List<String>): AppLink? = when {
    kind == INBOX && rest.isEmpty() -> AppLink.Inbox(account)

    kind == OUTBOX && rest.isEmpty() -> AppLink.Outbox(account)

    kind == SETTINGS && rest.size == 1 && rest[0] in listOf(INCOMING, OUTGOING) ->
        AppLink.ServerSettings(account, rest[0] == OUTGOING)

    else -> null
}

/**
 * Links that arrived before the screen could act on them, in order: a launch argument is read before the window
 * exists, and a link handed to the running app may arrive while a message is open. The screen takes them when it can.
 */
internal class AppLinkInbox {
    private val waiting = MutableStateFlow<List<AppLink>>(emptyList())
    val pending = waiting

    /** Offers the links of a launch's arguments or an Open call; those that are not ours are dropped. */
    fun offer(urls: List<String>) {
        val links = urls.mapNotNull(::parseAppLink)
        if (links.isNotEmpty()) waiting.update { (it + links).takeLast(MAX_PENDING_LINKS) }
    }

    fun take(): List<AppLink> {
        var taken = emptyList<AppLink>()
        waiting.update {
            taken = it
            emptyList()
        }
        return taken
    }

    private companion object {
        const val MAX_PENDING_LINKS = 10
    }
}
