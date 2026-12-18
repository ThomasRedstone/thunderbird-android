package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.delay
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.core.common.contact.ContactSuggestion
import net.thunderbird.core.common.contact.ContactSuggestionSource

/** Address-book source for recipient autocomplete; null where the phone address book is unavailable. */
@Suppress("CompositionLocalAllowlist") // Keeps the composer screen signature unchanged for a shared, optional service.
internal val LocalContactSuggestions = staticCompositionLocalOf<ContactSuggestionSource?> { null }

private const val MIN_QUERY = 2
private const val MAX_SHOWN = 5
private const val DEBOUNCE_MS = 150L
private val SEPARATORS = charArrayOf(',', ';')

/** Text of the recipient being typed: from the last separator before the cursor to the cursor. */
internal fun recipientToken(value: TextFieldValue): String {
    val end = value.selection.end.coerceIn(0, value.text.length)
    val head = value.text.substring(0, end)
    return head.substring(head.lastIndexOfAny(SEPARATORS) + 1).trim()
}

/** Replaces the token being typed with `Name <address>, ` and puts the cursor after it. */
internal fun applyRecipientSuggestion(value: TextFieldValue, suggestion: ContactSuggestion): TextFieldValue {
    val end = value.selection.end.coerceIn(0, value.text.length)
    val head = value.text.substring(0, end)
    val start = head.lastIndexOfAny(SEPARATORS) + 1
    val prefix = value.text.substring(0, start).let { if (it.isEmpty() || it.endsWith(" ")) it else "$it " }
    val rest = value.text.substring(end).trimStart()
    val inserted = recipientText(suggestion) + if (rest.startsWith(",") || rest.startsWith(";")) "" else ", "
    val text = prefix + inserted + rest
    return TextFieldValue(text, TextRange(prefix.length + inserted.length))
}

internal fun recipientText(suggestion: ContactSuggestion): String {
    val name = suggestion.name?.trim().orEmpty()
    if (name.isEmpty()) return suggestion.emailAddress
    val quoted = if (name.any { it in "\",;<>()[]:@\\." }) {
        "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") +
            "\""
    } else {
        name
    }
    return "$quoted <${suggestion.emailAddress}>"
}

@Composable
internal fun RecipientSuggestions(value: TextFieldValue, enabled: Boolean, onPick: (TextFieldValue) -> Unit) {
    val source = LocalContactSuggestions.current ?: return
    val token = recipientToken(value)
    var shown by remember { mutableStateOf(emptyList<ContactSuggestion>()) }
    LaunchedEffect(token, source, enabled) {
        if (!enabled || token.length < MIN_QUERY) {
            shown = emptyList()
        } else {
            delay(DEBOUNCE_MS)
            shown = source.suggest(token, MAX_SHOWN)
        }
    }
    shown.forEach { suggestion ->
        ButtonText(
            suggestion.name?.takeIf { it.isNotBlank() }?.let { "$it · ${suggestion.emailAddress}" }
                ?: suggestion.emailAddress,
            { onPick(applyRecipientSuggestion(value, suggestion)) },
            enabled = enabled,
        )
    }
}
