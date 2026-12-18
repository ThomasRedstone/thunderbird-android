package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import app.k9mail.feature.account.setup.navigation.AccountSetupNavHost
import app.k9mail.feature.account.setup.navigation.AccountSetupRoute
import app.k9mail.feature.onboarding.main.navigation.OnboardingNavHost
import app.k9mail.feature.onboarding.main.navigation.OnboardingRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.AccountSetupEvent
import net.thunderbird.app.ubuntutouch.AccountSetupState
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.ContentImportRuntime
import net.thunderbird.app.ubuntutouch.DefaultMessageListOptions
import net.thunderbird.app.ubuntutouch.ImportedFile
import net.thunderbird.app.ubuntutouch.MailNavigationDrawer
import net.thunderbird.app.ubuntutouch.MailWindowLifecycle
import net.thunderbird.app.ubuntutouch.MaliitKeyboard
import net.thunderbird.app.ubuntutouch.MessageSaveControls
import net.thunderbird.app.ubuntutouch.MessageSaveRuntime
import net.thunderbird.app.ubuntutouch.eventHandlerFor
import net.thunderbird.app.ubuntutouch.rememberCanonicalMessageListController
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState

private enum class MailDestination { ONBOARDING, SETUP, ACCOUNTS, MAILBOX, COMPOSE, SIGNATURES, SETTINGS }

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // Routes the app destinations.
internal fun MailApplicationScreen(
    keyboard: MaliitKeyboard?,
    createAccounts: () -> AccountSetupViewModel,
    createMailbox: () -> LiveMailViewModel,
    createComposer: () -> ComposerViewModel,
    lifecycle: MailWindowLifecycle,
    createSave: (() -> MessageSaveRuntime)? = null,
    createSignatures: (() -> SignatureSettingsViewModel)? = null,
    createMoves: (() -> MailMoveViewModel)? = null,
    messageListRenderer: MessageListContract.MessageListScreenRenderer? = null,
    messageListStateMachineFactory: MessageListContract.StateMachineFactory? = null,
    createServerSearch: (() -> ServerSearchViewModel)? = null,
    importRuntime: ContentImportRuntime? = null,
    hasAccounts: () -> Boolean = { true },
    settings: (@Composable (onClose: () -> Unit, openSignatures: () -> Unit) -> Unit)? = null,
    messageListOptions: StateFlow<UtMessageListSettings> = DefaultMessageListOptions,
) {
    val save = createSave?.let { loadOwnedMailModel(it)?.model }
    if (save != null) RegisterMailClose(save, lifecycle, save::flushForClose, {})
    val moves = createMoves?.let { loadOwnedMailModel(it) }
    if (moves != null) RegisterMailClose(moves, lifecycle, moves::flushForClose, moves::background)
    val serverSearch = createServerSearch?.let { loadOwnedMailModel(it) }
    if (serverSearch != null) {
        RegisterMailClose(serverSearch, lifecycle, serverSearch::flushForClose, serverSearch::background)
    }
    val transfers = collectMailboxTransfers(save?.state, { save?.event(it) }, moves?.state, { moves?.event(it) })
    var destination by remember {
        mutableStateOf(if (hasAccounts()) MailDestination.MAILBOX else MailDestination.ONBOARDING)
    }
    var composeRequest by remember { mutableStateOf<ComposeRequest?>(null) }
    var shareRequest by remember { mutableStateOf(emptyList<ImportedFile>()) }
    val shared = importRuntime?.inbox?.pending?.collectAsState()?.value.orEmpty()
    LaunchedEffect(shared) {
        if (shared.isNotEmpty() && hasAccounts()) {
            shareRequest = importRuntime?.inbox?.take().orEmpty()
            destination = MailDestination.COMPOSE
        }
    }
    when (destination) {
        // Thundermail sign-in is Android-only, so its routes fall back to the generic account setup wizard.
        MailDestination.ONBOARDING -> OnboardingNavHost(
            onFinish = { route ->
                destination =
                    if (route is OnboardingRoute.Onboarding) MailDestination.MAILBOX else MailDestination.SETUP
            },
        )

        MailDestination.SETUP -> AccountSetupNavHost(
            onBack = { destination = MailDestination.MAILBOX },
            // Thundermail and QR routes have no UT screen yet, so only a created account leaves the wizard.
            onFinish = { if (it is AccountSetupRoute.AccountSetup) destination = MailDestination.MAILBOX },
        )

        MailDestination.ACCOUNTS -> {
            val accounts = loadOwnedMailModel { createAccounts() }
            if (accounts != null) {
                RegisterMailClose(accounts, lifecycle, accounts::flushForClose, {})
                val state by accounts.state.collectAsState()
                AccountsDestination(state, accounts::event, keyboard) { destination = it }
            }
        }

        MailDestination.SIGNATURES -> {
            val signatures = createSignatures?.let { loadOwnedMailModel(it) }
            if (signatures != null) {
                RegisterMailClose(signatures, lifecycle, signatures::flushForClose, signatures::flushOnBackground)
                val state by signatures.state.collectAsState()
                SignatureSettingsDestination(state, signatures::event, keyboard) { destination = it }
            }
        }

        MailDestination.SETTINGS -> settings?.invoke(
            { destination = MailDestination.MAILBOX },
            { destination = MailDestination.SIGNATURES },
        ) ?: run { destination = MailDestination.MAILBOX }

        MailDestination.COMPOSE -> {
            val composer = loadOwnedMailModel(createComposer)
            if (composer != null) {
                RegisterMailClose(composer, lifecycle, composer::flushForClose, composer::flushOnBackground)
                LaunchedEffect(composer, composeRequest) {
                    composeRequest?.let { composer.event(ComposerEvent.Resume(it)) }
                    composeRequest = null
                }
                LaunchedEffect(composer, shareRequest) {
                    if (shareRequest.isNotEmpty()) composer.event(ComposerEvent.Share(shareRequest))
                    shareRequest = emptyList()
                }
                val attach = importRuntime?.let { rememberImportAttach(it, composer::event) }
                val state by composer.state.collectAsState()
                ComposerDestination(state, composer::event, keyboard, attach) { destination = it }
            }
        }

        MailDestination.MAILBOX -> {
            val mailbox = loadOwnedMailModel(createMailbox)
            if (mailbox != null) {
                RegisterMailClose(mailbox, lifecycle, mailbox::flushForClose, {})
                val controller = rememberCanonicalMessageListController(
                    mailbox.state,
                    mailbox::event,
                    messageListStateMachineFactory,
                    messageListOptions,
                )
                val state by mailbox.state.collectAsState()
                val canonicalState = controller?.state?.collectAsState()?.value
                val searchState = serverSearch?.state?.collectAsState()?.value
                ServerSearchPanel(
                    state,
                    searchState,
                    { serverSearch?.event(it) },
                    keyboard,
                    { mailbox.event(LiveMailEvent.ReloadCached) },
                ) {
                    MailboxDestination(
                        state,
                        mailbox::event,
                        keyboard,
                        MailboxNavigation({ destination = it }, {
                            composeRequest = it
                            destination = MailDestination.COMPOSE
                        }),
                        transfers,
                        messageListRenderer,
                        canonicalState,
                        controller.eventHandlerFor(canonicalState),
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountsDestination(
    state: AccountSetupState,
    onEvent: (AccountSetupEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    navigate: (MailDestination) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().mailBack(!state.busy) {
            if (state.editing) {
                onEvent(AccountSetupEvent.Cancel)
            } else {
                navigate(MailDestination.MAILBOX)
            }
            keyboard?.focus(false)
        },
    ) {
        NavigationButtons(state.busy, navigate, keyboard)
        AccountSetupScreen(state, onEvent, keyboard)
    }
}

@Composable
private fun SignatureSettingsDestination(
    state: SignatureSettingsState,
    onEvent: (SignatureSettingsEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    navigate: (MailDestination) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().mailBack(!state.busy) {
            if (state.account == null) {
                navigate(MailDestination.MAILBOX)
            } else {
                onEvent(SignatureSettingsEvent.Back)
            }
        },
    ) {
        NavigationButtons(state.busy || state.dirty, navigate, keyboard)
        SignatureSettingsScreen(state, onEvent, keyboard)
    }
}

private class MailboxNavigation(val navigate: (MailDestination) -> Unit, val compose: (ComposeRequest) -> Unit)
private class MailboxTransfers(
    val save: MessageSaveState?,
    val saveEvent: (MessageSaveEvent) -> Unit,
    val moves: MailMoveUiState?,
    val moveEvent: (MailMoveEvent) -> Unit,
)

@Composable
private fun collectMailboxTransfers(
    saveState: StateFlow<MessageSaveState>?,
    onSave: (MessageSaveEvent) -> Unit,
    moveState: StateFlow<MailMoveUiState>?,
    onMove: (MailMoveEvent) -> Unit,
): MailboxTransfers = MailboxTransfers(
    saveState?.collectAsState()?.value,
    onSave,
    moveState?.collectAsState()?.value,
    onMove,
)

@Composable
private fun MailboxDestination(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    navigation: MailboxNavigation,
    transfers: MailboxTransfers,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
) {
    var saving by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    val saveState = transfers.save
    val moveState = transfers.moves
    val exitMove = {
        moving = false
        onEvent(LiveMailEvent.ReloadCached)
    }
    LaunchedEffect(state.composeRequest) { state.composeRequest?.let(navigation.compose) }
    Column(
        Modifier.fillMaxSize().mailBack(!state.busy && moveState?.busy != true) {
            when {
                moving -> exitMove()
                saving -> saving = false
                else -> onEvent(LiveMailEvent.Back)
            }
        },
    ) {
        when {
            moving && moveState != null -> {
                ButtonText("Back to mailbox", exitMove, enabled = !moveState.busy)
                MailMoveScreen(moveState, transfers.moveEvent)
            }

            saving && saveState != null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                ButtonText("Back to mailbox", { saving = false })
                MessageSaveControls(saveState, transfers.saveEvent)
            }

            else -> MailboxContent(
                state,
                onEvent,
                keyboard,
                navigation,
                transfers,
                MailboxPanels({ saving = true }, { moving = true }),
                messageListRenderer,
                canonicalState,
                onCanonicalEvent,
            )
        }
    }
}

private class MailboxPanels(val save: () -> Unit, val move: () -> Unit)

@Composable
private fun MailboxContent(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    navigation: MailboxNavigation,
    transfers: MailboxTransfers,
    panels: MailboxPanels,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
) {
    val saveState = transfers.save
    MailNavigationDrawer(
        state = state,
        onEvent = onEvent,
        onAccounts = { navigation.navigate(MailDestination.ACCOUNTS) },
        onSettings = { navigation.navigate(MailDestination.SETTINGS) },
        onAddAccount = { navigation.navigate(MailDestination.SETUP) },
    ) { openDrawer ->
        LiveMailScreen(
            state,
            keyboard,
            openNavigation = openDrawer,
            onCompose = { navigation.navigate(MailDestination.COMPOSE) },
            banner = {
                if (saveState?.pending?.record != null || saveState?.notice != null) {
                    ButtonText("Review message transfer", panels.save)
                }
                if (transfers.moves != null) {
                    ButtonText("Move / copy history", {
                        transfers.moveEvent(MailMoveEvent.Open())
                        panels.move()
                    })
                }
            },
            onAddAccount = { navigation.navigate(MailDestination.SETUP) },
            onSave = saveState?.let { saved ->
                { request ->
                    keyboard?.focus(false)
                    if (!saved.busy && saved.pending?.record == null) transfers.saveEvent(request)
                    panels.save()
                }
            },
            onMove = transfers.moves?.let {
                { request ->
                    keyboard?.focus(false)
                    transfers.moveEvent(request)
                    panels.move()
                }
            },
            onEvent = onEvent,
            messageListRenderer = messageListRenderer,
            canonicalState = canonicalState,
            onCanonicalEvent = onCanonicalEvent,
        )
    }
}

@Composable
private fun RegisterMailClose(
    owner: AutoCloseable,
    lifecycle: MailWindowLifecycle,
    save: suspend () -> Boolean,
    background: () -> Unit,
) {
    DisposableEffect(owner, lifecycle) {
        val registration = lifecycle.register(save, background)
        onDispose { registration.close() }
    }
}

private val NAVIGATION_BUTTONS = listOf(
    MailDestination.ACCOUNTS to "Accounts",
    MailDestination.MAILBOX to "Mailboxes",
    MailDestination.COMPOSE to "Write",
    MailDestination.SIGNATURES to "Signatures",
    MailDestination.SETTINGS to "Settings",
)

@Composable
private fun NavigationButtons(busy: Boolean, navigate: (MailDestination) -> Unit, keyboard: MaliitKeyboard?) {
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        NAVIGATION_BUTTONS.forEach { (destination, label) ->
            ButtonText(
                label,
                {
                    keyboard?.focus(false)
                    navigate(destination)
                },
                enabled = !busy,
            )
        }
    }
}

@Composable
private fun <T : AutoCloseable> loadOwnedMailModel(create: () -> T): T? {
    var loaded by remember { mutableStateOf<T?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            loaded = withContext(Dispatchers.IO) { create() }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            failed = true
        }
    }
    DisposableEffect(loaded) {
        val owned = loaded
        onDispose { owned?.close() }
    }
    val current = loaded
    if (current == null) {
        TextBodyLarge(if (failed) "Unable to open storage. Reopen the app to retry." else "Opening storage…")
    }
    return current
}

internal fun Modifier.mailBack(enabled: Boolean, back: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) {
        if (enabled) back()
        true
    } else {
        false
    }
}

@Composable
private fun ComposerDestination(
    state: ComposerState,
    onEvent: (ComposerEvent) -> Unit,
    keyboard: MaliitKeyboard?,
    attach: (@Composable () -> Unit)?,
    navigate: (MailDestination) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().mailBack(!state.busy) {
            keyboard?.focus(false)
            if (state.account == null) navigate(MailDestination.MAILBOX) else onEvent(ComposerEvent.Back)
        },
    ) {
        NavigationButtons(state.busy || state.dirty, navigate, keyboard)
        ComposerScreen(state, onEvent, keyboard, attach)
    }
}
