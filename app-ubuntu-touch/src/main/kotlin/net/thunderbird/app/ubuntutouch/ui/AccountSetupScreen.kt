package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import net.thunderbird.app.ubuntutouch.AccountField
import net.thunderbird.app.ubuntutouch.AccountSetupEvent
import net.thunderbird.app.ubuntutouch.AccountSetupState
import net.thunderbird.app.ubuntutouch.MailProviderPreset
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.MaliitTextEdit
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_action_add_account
import net.thunderbird.app.ubuntutouch.resources.ut_action_cancel
import net.thunderbird.app.ubuntutouch.resources.ut_action_remove_account
import net.thunderbird.app.ubuntutouch.resources.ut_title_accounts
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.atom.text.TextTitleLarge
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlined
import net.thunderbird.components.ui.bolt.atom.textfield.TextFieldOutlinedPassword
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AccountSetupScreen(
    state: AccountSetupState,
    onEvent: (AccountSetupEvent) -> Unit,
    keyboard: MaliitKeyboard?,
) {
    val height = keyboard?.height?.collectAsState()?.value ?: 0
    val windowHeight = LocalWindowInfo.current.containerSize.height.coerceAtLeast(0)
    val inset = with(LocalDensity.current) { height.coerceIn(0, windowHeight).toDp() }
    Column(
        Modifier.fillMaxSize().padding(16.dp).padding(bottom = inset).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextTitleLarge(if (state.editing) "Account setup" else stringResource(Res.string.ut_title_accounts))
        state.message?.let { TextBodyLarge(it) }
        if (state.busy && !state.signingIn) TextBodyLarge("Saving changes…")
        when {
            state.editing -> AccountForm(state, onEvent, keyboard)

            state.pendingRemoval != null -> {
                TextBodyLarge(
                    "Remove this account, its saved credentials and local cached mail? Mail on the server will remain.",
                )
                ButtonText(stringResource(Res.string.ut_action_remove_account), {
                    onEvent(AccountSetupEvent.ConfirmRemoval)
                }, enabled = !state.busy)
                ButtonText("Keep account", {
                    onEvent(AccountSetupEvent.CancelRemoval)
                }, enabled = !state.busy)
            }

            else -> AccountList(state, onEvent)
        }
    }
}

@Composable
private fun AccountList(state: AccountSetupState, onEvent: (AccountSetupEvent) -> Unit) {
    TextBodyLarge(
        "Manual IMAP/SMTP setup. Saved accounts can receive foreground mail from Mailboxes. " +
            "Use Write for drafts, the outbox and explicit foreground sending.",
    )
    if (state.cleanupPending) {
        TextBodyLarge("Credential cleanup needs attention. Unlock the system keyring, then retry.")
        ButtonText("Retry credential cleanup", {
            onEvent(AccountSetupEvent.RetryCredentialCleanup)
        }, enabled = !state.busy)
    }
    state.accounts.forEach { account ->
        TextBodyLarge(account.displayName)
        ButtonText("Edit ${account.displayName}", {
            onEvent(AccountSetupEvent.Edit(account.id))
        }, enabled = !state.busy)
        ButtonText("Remove ${account.displayName}", {
            onEvent(AccountSetupEvent.RequestRemoval(account.id))
        }, enabled = !state.busy)
    }
    ButtonText(stringResource(Res.string.ut_action_add_account), {
        onEvent(AccountSetupEvent.New)
    }, enabled = !state.busy)
}

@Composable
private fun AccountAuthenticationChoices(state: AccountSetupState, onEvent: (AccountSetupEvent) -> Unit) {
    if (state.editingId != null && state.providerId == null) {
        TextBodyLarge("Leave both password fields blank to keep your saved passwords.")
    }

    if (state.editingId == null && state.providers.isNotEmpty()) {
        ButtonText("Password or app password", {
            onEvent(AccountSetupEvent.SelectProvider(null))
        }, enabled = !state.busy)
        state.providers.forEach { provider ->
            ButtonText(provider.name, { onEvent(AccountSetupEvent.SelectProvider(provider.id)) }, enabled = !state.busy)
        }
    }
    if (state.editingId == null && state.providerId == null) {
        TextBodyLarge("Fill in server settings for:")
        MailProviderPreset.entries.forEach { preset ->
            ButtonText(preset.label, { onEvent(AccountSetupEvent.ApplyPreset(preset)) }, enabled = !state.busy)
        }
        state.preset?.let { TextBodyLarge(it.appPasswordHint) }
    }
    if (state.providerId != null) {
        TextBodyLarge(
            if (state.providerAvailable) {
                "Sign in using your provider's browser page. Your password is not entered in this app."
            } else {
                "Sign-in is currently unavailable for this provider."
            },
        )
    }
}

@Composable
private fun AccountForm(state: AccountSetupState, onEvent: (AccountSetupEvent) -> Unit, keyboard: MaliitKeyboard?) {
    val focusManager = LocalFocusManager.current
    val onFocus = rememberAccountFocus(state, onEvent, keyboard)
    AccountAuthenticationChoices(state, onEvent)
    state.visibleFields.forEach { field ->
        val modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
            onFocus(field, focus.isFocused)
        }
        val change = { value: androidx.compose.ui.text.input.TextFieldValue ->
            onEvent(AccountSetupEvent.Change(field, value))
        }
        if (field.secret) {
            TextFieldOutlinedPassword(
                state.fields.getValue(field),
                change,
                modifier,
                label = field.label,
                isEnabled = !state.busy,
            )
        } else {
            TextFieldOutlined(
                state.fields.getValue(field),
                change,
                modifier,
                label = field.label,
                isEnabled = !state.busy,
            )
        }
        when (field) {
            AccountField.IMAP_PORT -> ButtonText(
                if (state.imapStartTls) "IMAP: STARTTLS required" else "IMAP: direct TLS",
                { onEvent(AccountSetupEvent.StartTls(incoming = true, enabled = !state.imapStartTls)) },
                enabled = !state.busy,
            )

            AccountField.SMTP_PORT -> ButtonText(
                if (state.smtpStartTls) "SMTP: STARTTLS required" else "SMTP: direct TLS",
                { onEvent(AccountSetupEvent.StartTls(incoming = false, enabled = !state.smtpStartTls)) },
                enabled = !state.busy,
            )

            else -> Unit
        }
    }
    ButtonText(if (state.providerId == null) "Save account" else "Sign in with browser", {
        focusManager.clearFocus()
        onEvent(AccountSetupEvent.Save)
    }, enabled = !state.busy && state.providerAvailable)
    ButtonText(stringResource(Res.string.ut_action_cancel), {
        focusManager.clearFocus()
        onEvent(AccountSetupEvent.Cancel)
    }, enabled = !state.busy || (state.signingIn && !state.cancelling))
}

@Composable
private fun rememberAccountFocus(
    state: AccountSetupState,
    onEvent: (AccountSetupEvent) -> Unit,
    keyboard: MaliitKeyboard?,
): (AccountField, Boolean) -> Unit {
    var focusedField by remember { mutableStateOf<AccountField?>(null) }
    val latestState by rememberUpdatedState(state)
    val focusManager = LocalFocusManager.current
    DisposableEffect(keyboard) {
        onDispose { keyboard?.focus(false) }
    }
    LaunchedEffect(keyboard) {
        keyboard?.events?.collect { event ->
            val field = focusedField
            if (field != null && keyboard.focused && !latestState.busy) {
                if (event == MaliitTextEdit.Enter) {
                    focusManager.clearFocus()
                } else {
                    onEvent(AccountSetupEvent.KeyboardEdit(field, event))
                }
            }
        }
    }
    return { field, focused ->
        if (focused) {
            focusedField = field
        } else if (focusedField == field) {
            focusedField = null
        }
        keyboard?.focus(focused, hiddenText = field.secret)
    }
}
