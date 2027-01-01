package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.AppLinkInbox
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.ContentImportRuntime
import net.thunderbird.app.ubuntutouch.DefaultMessageListOptions
import net.thunderbird.app.ubuntutouch.ImportedFile
import net.thunderbird.app.ubuntutouch.LinkAction
import net.thunderbird.app.ubuntutouch.MailNavigationDrawer
import net.thunderbird.app.ubuntutouch.MailWindowLifecycle
import net.thunderbird.app.ubuntutouch.MessageSaveControls
import net.thunderbird.app.ubuntutouch.MessageSaveRuntime
import net.thunderbird.app.ubuntutouch.StartupTrace
import net.thunderbird.app.ubuntutouch.eventHandlerFor
import net.thunderbird.app.ubuntutouch.rememberCanonicalMessageListController
import net.thunderbird.app.ubuntutouch.resources.Res
import net.thunderbird.app.ubuntutouch.resources.ut_outbox_title
import net.thunderbird.app.ubuntutouch.settings.UtMessageListSettings
import net.thunderbird.app.ubuntutouch.toAction
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodyLarge
import net.thunderbird.components.ui.bolt.organism.banner.global.ErrorBannerGlobalNotificationCard
import net.thunderbird.components.ui.bolt.organism.banner.global.InfoBannerGlobalNotificationCard
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.list.ui.MessageListContract
import net.thunderbird.feature.mail.message.list.ui.event.MessageListEvent
import net.thunderbird.feature.mail.message.list.ui.state.MessageListState
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

private enum class MailDestination { ONBOARDING, SETUP, MAILBOX, COMPOSE, SETTINGS }

@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod") // Routes the app destinations.
internal fun MailApplicationScreen(
    createMailbox: () -> LiveMailViewModel,
    createComposer: () -> ComposerViewModel,
    lifecycle: MailWindowLifecycle,
    createSave: (() -> MessageSaveRuntime)? = null,
    createMoves: (() -> MailMoveViewModel)? = null,
    messageListRenderer: MessageListContract.MessageListScreenRenderer? = null,
    messageListStateMachineFactory: MessageListContract.StateMachineFactory? = null,
    importRuntime: ContentImportRuntime? = null,
    links: AppLinkInbox? = null,
    hasAccounts: () -> Boolean = { true },
    settings: (@Composable (onClose: () -> Unit, fixPasswordOf: AccountId?, outgoing: Boolean) -> Unit)? = null,
    messageListOptions: StateFlow<UtMessageListSettings> = DefaultMessageListOptions,
    /** Called once the first message list shows with no sync running: start-up has settled. */
    onIdle: () -> Unit = {},
    /** Called when the welcome page shows, or the Mailboxes page with no account: the setup wizard is likely next. */
    onNoAccount: () -> Unit = {},
) {
    val save = createSave?.let { loadOwnedMailModel(it)?.model }
    if (save != null) RegisterMailClose(save, lifecycle, save::flushForClose, {})
    val moves = createMoves?.let { loadOwnedMailModel(it) }
    if (moves != null) RegisterMailClose(moves, lifecycle, moves::flushForClose, moves::background)
    val transfers = collectMailboxTransfers(save?.state, { save?.event(it) }, moves?.state, { moves?.event(it) })
    var destination by remember {
        mutableStateOf(if (hasAccounts()) MailDestination.MAILBOX else MailDestination.ONBOARDING)
    }
    var composeRequest by remember { mutableStateOf<ComposeRequest?>(null) }
    var passwordFix by remember { mutableStateOf<AccountId?>(null) }
    var shareRequest by remember { mutableStateOf(emptyList<ImportedFile>()) }
    var mailboxRequest by remember { mutableStateOf<LiveMailEvent?>(null) }
    var composerRequest by remember { mutableStateOf<ComposerEvent?>(null) }
    var outgoingFix by remember { mutableStateOf(false) }
    val arrived = links?.pending?.collectAsState()?.value.orEmpty()
    LaunchedEffect(arrived) {
        // A link (a mailto: or a tapped notification) opens its place; the newest wins. With no account yet it waits.
        if (arrived.isEmpty() || !hasAccounts()) return@LaunchedEffect
        when (val action = links?.take()?.lastOrNull()?.toAction()) {
            is LinkAction.NewMessage -> {
                composerRequest = ComposerEvent.Mailto(action.seed)
                destination = MailDestination.COMPOSE
            }

            is LinkAction.ShowOutbox -> {
                composerRequest = ComposerEvent.ShowOutbox(action.account)
                destination = MailDestination.COMPOSE
            }

            is LinkAction.ShowInbox -> {
                mailboxRequest = LiveMailEvent.OpenAccount(action.account)
                destination = MailDestination.MAILBOX
            }

            is LinkAction.ShowServerSettings -> {
                passwordFix = action.account
                outgoingFix = action.outgoing
                destination = MailDestination.SETTINGS
            }

            null -> Unit
        }
    }
    val shared = importRuntime?.inbox?.pending?.collectAsState()?.value.orEmpty()
    LaunchedEffect(shared) {
        if (shared.isNotEmpty() && hasAccounts()) {
            shareRequest = importRuntime?.inbox?.take().orEmpty()
            destination = MailDestination.COMPOSE
        }
    }
    // A tap that changes the destination shows its pressed state before the new destination composes.
    when (shownAfterPressFeedback(destination)) {
        // Thundermail sign-in is Android-only, so its routes fall back to the generic account setup wizard.
        MailDestination.ONBOARDING -> {
            LaunchedEffect(Unit) { onNoAccount() }
            OnboardingNavHost(
                onFinish = { route ->
                    destination =
                        if (route is OnboardingRoute.Onboarding) MailDestination.MAILBOX else MailDestination.SETUP
                },
            )
        }

        MailDestination.SETUP -> AccountSetupNavHost(
            onBack = { destination = MailDestination.MAILBOX },
            // Thundermail and QR routes have no UT screen yet, so only a created account leaves the wizard.
            onFinish = { if (it is AccountSetupRoute.AccountSetup) destination = MailDestination.MAILBOX },
        )

        MailDestination.SETTINGS -> key(passwordFix, outgoingFix) {
            settings?.invoke({
                passwordFix = null
                outgoingFix = false
                destination = MailDestination.MAILBOX
            }, passwordFix, outgoingFix)
                ?: run { destination = MailDestination.MAILBOX }
        }

        MailDestination.COMPOSE -> {
            val composer = loadOwnedMailModel(createComposer)
            if (composer != null) {
                RegisterMailClose(composer, lifecycle, composer::flushForClose, composer::flushOnBackground)
                LaunchedEffect(composer, composeRequest) {
                    composeRequest?.let { composer.event(ComposerEvent.Resume(it)) }
                    composeRequest = null
                }
                LaunchedEffect(composer, composerRequest) {
                    composerRequest?.let { composer.event(it) }
                    composerRequest = null
                }
                LaunchedEffect(composer, shareRequest) {
                    if (shareRequest.isNotEmpty()) composer.event(ComposerEvent.Share(shareRequest))
                    shareRequest = emptyList()
                }
                val attach = importRuntime?.let { rememberImportAttach(it, composer::event) }
                val state by composer.state.collectAsState()
                ComposerDestination(state, composer::event, attach) { destination = it }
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
                LaunchedEffect(mailbox, mailboxRequest) {
                    mailboxRequest?.let { mailbox.event(it) }
                    mailboxRequest = null
                }
                val state by mailbox.state.collectAsState()
                val noAccount = state.accounts.isEmpty() && !state.busy
                LaunchedEffect(noAccount) { if (noAccount && !hasAccounts()) onNoAccount() }
                val canonicalState = controller?.state?.collectAsState()?.value
                MailboxDestination(
                    state,
                    mailbox::event,
                    MailboxNavigation(
                        { destination = it },
                        {
                            composeRequest = it
                            destination = MailDestination.COMPOSE
                        },
                        {
                            passwordFix = it
                            destination = MailDestination.SETTINGS
                        },
                        {
                            composerRequest = it
                            destination = MailDestination.COMPOSE
                        },
                    ),
                    transfers,
                    messageListRenderer,
                    canonicalState,
                    controller.eventHandlerFor(canonicalState),
                    messageListOptions.collectAsState().value,
                    onIdle,
                )
            }
        }
    }
}

private class MailboxNavigation(
    val navigate: (MailDestination) -> Unit,
    val compose: (ComposeRequest) -> Unit,
    val fixPassword: (AccountId) -> Unit,
    /** Opens the composer on [ComposerEvent]: Write for a new message, ShowOutbox for the Outbox. */
    val composer: (ComposerEvent) -> Unit,
)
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
    navigation: MailboxNavigation,
    transfers: MailboxTransfers,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
    readerSettings: UtMessageListSettings,
    onIdle: () -> Unit,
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
    if (canonicalState is MessageListState.LoadedMessages && canonicalState.messages.isNotEmpty()) {
        LaunchedEffect(Unit) { StartupTrace.mark("first-list-rows") }
    }
    if (canonicalState is MessageListState.LoadedMessages && canonicalState.messages.isNotEmpty() && !state.busy) {
        LaunchedEffect(Unit) { onIdle() }
    }
    // Escape is back. It is caught inside the drawer, not around it, so that an open drawer sees it first and closes,
    // as Thunderbird's back closes an open drawer before anything else (MessageHomeActivity.handleOnBackPressed).
    val back = Modifier.mailBack(!state.busy && moveState?.busy != true) {
        when {
            moving -> exitMove()
            saving -> saving = false
            else -> onEvent(LiveMailEvent.Back)
        }
    }
    // The tap that opens the move or save page shows its pressed state before the page composes.
    val movingShown = shownAfterPressFeedback(moving)
    val savingShown = shownAfterPressFeedback(saving)
    Column(Modifier.fillMaxSize()) {
        when {
            movingShown && moveState != null -> Column(Modifier.fillMaxSize().then(back)) {
                ButtonText("Back to mailbox", exitMove, enabled = !moveState.busy)
                MailMoveScreen(moveState, transfers.moveEvent)
            }

            savingShown && saveState != null -> Column(back.verticalScroll(rememberScrollState())) {
                ButtonText("Back to mailbox", { saving = false })
                MessageSaveControls(saveState, transfers.saveEvent)
            }

            else -> MailboxContent(
                state,
                onEvent,
                navigation,
                transfers,
                MailboxPanels({ saving = true }, { moving = true }),
                messageListRenderer,
                canonicalState,
                onCanonicalEvent,
                readerSettings,
                modifier = back,
            )
        }
    }
}

private class MailboxPanels(val save: () -> Unit, val move: () -> Unit)

@Composable
private fun MailboxContent(
    state: LiveMailState,
    onEvent: (LiveMailEvent) -> Unit,
    navigation: MailboxNavigation,
    transfers: MailboxTransfers,
    panels: MailboxPanels,
    messageListRenderer: MessageListContract.MessageListScreenRenderer?,
    canonicalState: MessageListState?,
    onCanonicalEvent: ((MessageListEvent) -> Unit)?,
    readerSettings: UtMessageListSettings,
    modifier: Modifier = Modifier,
) {
    val saveState = transfers.save
    MailNavigationDrawer(
        state = state,
        onEvent = onEvent,
        onAccounts = { navigation.navigate(MailDestination.SETTINGS) },
        onSettings = { navigation.navigate(MailDestination.SETTINGS) },
        onAddAccount = { navigation.navigate(MailDestination.SETUP) },
        onOutbox = { navigation.composer(ComposerEvent.ShowOutbox(it)) },
    ) { openDrawer ->
        Box(modifier.fillMaxSize()) {
            LiveMailScreen(
                state,
                openNavigation = openDrawer,
                // Thunderbird's Write: a new message from the open account, or the default one in the Unified Inbox.
                onCompose = { navigation.composer(ComposerEvent.Write(state.account)) },
                banner = { MailboxBanners(state, navigation, saveState, panels) },
                menu = mailboxMenu(
                    transfers,
                    panels,
                    outbox(state, navigation, stringResource(Res.string.ut_outbox_title)),
                ),
                onAddAccount = { navigation.navigate(MailDestination.SETUP) },
                onSave = saveState?.let { saved ->
                    { request ->
                        if (!saved.busy && saved.pending?.record == null) transfers.saveEvent(request)
                        panels.save()
                    }
                },
                onMove = transfers.moves?.let {
                    { request ->
                        transfers.moveEvent(request)
                        panels.move()
                    }
                },
                readerSettings = readerSettings,
                onEvent = onEvent,
                messageListRenderer = messageListRenderer,
                canonicalState = canonicalState,
                onCanonicalEvent = onCanonicalEvent,
            )
        }
    }
}

/** Thunderbird's global banners sit under the top bar, full width, each with its one action. */
@Composable
private fun MailboxBanners(
    state: LiveMailState,
    navigation: MailboxNavigation,
    saveState: MessageSaveState?,
    panels: MailboxPanels,
) {
    state.passwordRejected?.let { account ->
        ErrorBannerGlobalNotificationCard(
            text = "Password rejected",
            action = { ButtonText("Update password", { navigation.fixPassword(account) }, enabled = !state.busy) },
        )
    }
    if (saveState?.pending?.record != null || saveState?.notice != null) {
        InfoBannerGlobalNotificationCard(
            text = "Message transfer",
            action = { ButtonText("Review message transfer", panels.save) },
        )
    }
}

/**
 * The account's Outbox (queued, failed and uncertain messages, local drafts and the Sent folder setting), for the open
 * account or the default one; null without accounts. Write used to pass through it; now the overflow menu opens it.
 */
private fun outbox(state: LiveMailState, navigation: MailboxNavigation, label: String): MailMenuEntry? {
    val account = state.account ?: state.accounts.firstOrNull()?.id ?: return null
    return MailMenuEntry(label) { navigation.composer(ComposerEvent.ShowOutbox(account)) }
}

/** The overflow menu's entries: the Outbox, and the move / copy history once a move panel exists. */
private fun mailboxMenu(
    transfers: MailboxTransfers,
    panels: MailboxPanels,
    outbox: MailMenuEntry?,
): ImmutableList<MailMenuEntry> = listOfNotNull(
    outbox,
    transfers.moves?.let {
        MailMenuEntry("Move / copy history") {
            transfers.moveEvent(MailMoveEvent.Open())
            panels.move()
        }
    },
).toImmutableList()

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

@Suppress("TooGenericExceptionCaught")
@Composable
private fun <T : AutoCloseable> loadOwnedMailModel(create: () -> T): T? {
    var loaded by remember { mutableStateOf<T?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            loaded = withContext(Dispatchers.IO) { create() }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            // Storage set-up can fail in many ways (SQLite, file system, migrations);
            // all of them end in the same retry banner.
            KoinPlatform.getKoinOrNull()?.getOrNull<Logger>()?.error(
                tag = "MailApplicationScreen",
                throwable = exception,
            ) {
                "Opening mail storage failed"
            }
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
    attach: ComposerAttach?,
    navigate: (MailDestination) -> Unit,
) {
    // Sent, discarded or left: MessageCompose finishes and the message list is back.
    LaunchedEffect(state.closed) { if (state.closed) navigate(MailDestination.MAILBOX) }
    Column(
        Modifier.fillMaxSize().mailBack(!state.busy) {
            if (state.account == null) navigate(MailDestination.MAILBOX) else onEvent(ComposerEvent.Back)
        },
    ) {
        ComposerScreen(state, onEvent, attach)
    }
}
