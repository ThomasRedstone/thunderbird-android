package net.thunderbird.app.ubuntutouch.ui

import androidx.compose.ui.text.input.TextFieldValue
import com.fsck.k9.message.QuotedTextMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.thunderbird.app.ubuntutouch.ComposeField
import net.thunderbird.app.ubuntutouch.ComposerEvent
import net.thunderbird.app.ubuntutouch.ComposerOutbox
import net.thunderbird.app.ubuntutouch.ComposerState
import net.thunderbird.app.ubuntutouch.FromChoice
import net.thunderbird.app.ubuntutouch.ImportedFile
import net.thunderbird.app.ubuntutouch.MailOperation
import net.thunderbird.app.ubuntutouch.OutgoingMail
import net.thunderbird.app.ubuntutouch.OutgoingMailStore
import net.thunderbird.app.ubuntutouch.OutgoingState
import net.thunderbird.app.ubuntutouch.ResponseSeed
import net.thunderbird.app.ubuntutouch.SentCopyStore
import net.thunderbird.app.ubuntutouch.UtAccountManager
import net.thunderbird.app.ubuntutouch.UtIdentityStore
import net.thunderbird.app.ubuntutouch.UtQuoteResources
import net.thunderbird.app.ubuntutouch.applyMaliitEdit
import net.thunderbird.core.ui.contract.mvi.BaseViewModel
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.message.composer.response.IdentitySignature
import net.thunderbird.feature.mail.message.composer.ui.CcBccVisibility
import net.thunderbird.feature.mail.message.composer.ui.IdentityOption
import net.thunderbird.feature.mail.message.composer.ui.initialQuotedTextMode

@Suppress("TooManyFunctions") // Composer events, serialized IO and lifecycle orchestration.
internal class ComposerViewModel(
    private val manager: UtAccountManager,
    private val store: OutgoingMailStore,
    /** Queued mail lives in Thunderbird's Outbox and is sent by its controller. */
    private val outbox: ComposerOutbox,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    private val sentFolders: SentCopyStore? = null,
    private val identityStore: UtIdentityStore? = null,
) : BaseViewModel<ComposerState, ComposerEvent, Nothing>(initialState = ComposerState(manager.findAll())),
    AutoCloseable {
    private var uiState: ComposerState
        get() = state.value
        set(value) = updateState { value }
    private val writes = Mutex()
    private var autosave: Job? = null
    private var activeOperation: MailOperation? = null
    private var localWork: Job? = null
    private var localWorkFailed = false

    override fun event(event: ComposerEvent) {
        val current = state.value
        if (event == ComposerEvent.Cancel) {
            cancel(current)
            return
        }
        if (current.busy || handleSideEvents(event, current)) return
        when (event) {
            is ComposerEvent.Change -> change(event.field, event.value)

            is ComposerEvent.Keyboard -> change(
                event.field,
                applyMaliitEdit(current.fields.getValue(event.field), event.edit),
            )

            ComposerEvent.Save -> operate { mirrored(saveDraft(it)) }

            ComposerEvent.Queue -> queue(current)

            ComposerEvent.Send -> send(retry = false, acknowledge = false)

            ComposerEvent.Retry -> reviewRetry(current)

            ComposerEvent.ConfirmRetry -> if (current.confirmRetry) send(retry = true, acknowledge = true)

            ComposerEvent.CancelRetry -> uiState = current.copy(confirmRetry = false)

            else -> navigate(event, current)
        }
    }

    /**
     * Sends the draft, unless the subject is empty and the user has not yet been told (Thunderbird's prompt). This is
     * Thunderbird's Send: the message goes into the Outbox and the Outbox is sent at once
     * (MessagingController.sendMessage); one that cannot go now stays there with its reason.
     */
    private fun queue(current: ComposerState) {
        if (warnsEmptySubject(current)) {
            uiState = current.copy(emptySubjectNotified = true)
            return
        }
        val operation = MailOperation()
        operate(operation) {
            val saved = saveDraft(it)
            val account = checkNotNull(manager.findById(checkNotNull(saved.account)))
            val id = checkNotNull(saved.selected).id
            val identity = identityStore?.list(account)?.getOrNull(saved.identity)?.identity
            val queued = outbox.queue(account, id, identity).id
            val notice = try {
                outbox.send(account.id, queued, operation, retry = false, acknowledge = false)
            } catch (exception: CancellationException) {
                throw exception
            } catch (@Suppress("TooGenericExceptionCaught") _: Exception) {
                "Saved in the Outbox but not sent yet. Open it from the Outbox and tap Send now."
            }
            // Thunderbird closes the composer once the message is handed over; one still in the Outbox stays shown
            // with its reason.
            if (outbox.find(account.id, queued) == null) {
                reload(saved, null).copy(notice = notice, closed = true)
            } else {
                reload(saved, queued).copy(notice = notice)
            }
        }
    }

    /** Thunderbird warns once about an empty subject and sends on the next try (MessageCompose.checkToSendMessage). */
    private fun warnsEmptySubject(current: ComposerState): Boolean =
        !current.emptySubjectNotified &&
            current.fields[ComposeField.SUBJECT]?.text.orEmpty().isEmpty()

    private fun reviewRetry(current: ComposerState) {
        if (current.selected?.state == OutgoingState.UNCERTAIN || current.selected?.hasUncertainAttempt == true) {
            uiState = current.copy(confirmRetry = true)
        } else {
            send(retry = true, acknowledge = false)
        }
    }

    private fun handleSideEvents(event: ComposerEvent, current: ComposerState): Boolean =
        handleFiling(event, current) || handleHeader(event, current) || handleAttachment(event) ||
            handleLink(event)

    private fun handleHeader(event: ComposerEvent, current: ComposerState): Boolean {
        when (event) {
            is ComposerEvent.Identity -> chooseIdentity(current, event.index)

            is ComposerEvent.FromAccount -> if (event.account == current.account) {
                chooseIdentity(current, event.index)
            } else {
                operate { moveDraft(it, event.account, event.index) }
            }

            ComposerEvent.ExpandCcBcc -> uiState = current.copy(ccBcc = current.ccBcc.expanded())

            is ComposerEvent.QuotedText -> chooseQuotedText(current, event.mode)

            ComposerEvent.EditQuote -> editQuote(current)

            is ComposerEvent.ReadReceipt -> requestReadReceipt(current, event.requested)

            else -> return false
        }
        return true
    }

    /** Stored with the draft at once, so the next save, queue or reopen sees the same choice. */
    private fun requestReadReceipt(current: ComposerState, requested: Boolean) {
        val draft = current.selected?.takeIf { !outbox.owns(it.id) } ?: return
        store.setReadReceipt(draft.id, requested)
        uiState = current.copy(readReceipt = requested, edited = true)
    }

    /**
     * Thunderbird's remove / include quoted text, stored with the draft: a removed quote is left out when the message
     * is sent, and stays removed when the draft is reopened.
     */
    private fun chooseQuotedText(current: ComposerState, mode: QuotedTextMode) {
        val draft = current.selected?.takeIf { it.state == OutgoingState.DRAFT && !outbox.owns(it.id) }
        if (draft != null) store.setQuotedTextMode(draft.id, mode)
        uiState = current.copy(quoteMode = mode, edited = draft != null || current.edited)
    }

    /** Thunderbird's "Edit quoted text" forces plain text: the quote becomes editable and the HTML part goes. */
    private fun editQuote(current: ComposerState) {
        val draft = current.selected?.takeIf { it.state == OutgoingState.DRAFT && !outbox.owns(it.id) } ?: return
        store.editQuoteAsText(draft.id)
        uiState = current.copy(quoteHtml = false, edited = true)
    }

    /** Choosing another account's identity in From moves the draft to that account, attachments and all. */
    private fun moveDraft(current: ComposerState, to: AccountId, index: Int): ComposerState {
        val saved = saveDraft(current)
        val from = checkNotNull(saved.account)
        val draft = saved.selected?.takeIf { it.state == OutgoingState.DRAFT && !outbox.owns(it.id) }
        val owner = manager.findById(to)
        if (draft == null || owner == null) return saved
        store.moveDraft(from, draft.id, to)
        // The copy filed in the old account's Drafts folder would otherwise stay there as a second draft.
        discardCopy(from, draft.id)
        identityStore?.let { identities ->
            identities.list(owner).getOrNull(index)?.let { identities.pick(draft.id, it) }
        }
        return reload(saved.copy(account = to), draft.id).copy(edited = true)
    }

    /**
     * Thunderbird's back from the composer: a message with nothing in it is dropped, any other is kept as a draft
     * and, when it changed, filed in the Drafts folder again. The composer then closes.
     */
    private fun leave(current: ComposerState): ComposerState {
        val saved = saveDraft(current)
        val account = checkNotNull(saved.account)
        val draft = checkNotNull(saved.selected)
        if (isEmptyDraft(saved)) {
            store.delete(account, draft.id)
            discardCopy(account, draft.id)
        } else if (current.edited) {
            mirrored(saved)
        }
        return reload(saved, null).copy(closed = true)
    }

    /**
     * Drops the copy of a draft filed in the account's Drafts folder. Best effort, as filing it is: a copy left
     * behind is a stale draft on the server, not lost mail.
     */
    private fun discardCopy(account: AccountId, draft: String) {
        runCatching { outbox.discardDraftCopy(account, draft) }.getOrDefault(Unit)
    }

    private fun isEmptyDraft(state: ComposerState): Boolean =
        state.fields.values.all { it.text.isBlank() } && state.attachments.isEmpty()

    /** Thunderbird's Discard: the draft goes, with its copy in the Drafts folder, and the composer closes. */
    private fun discard(current: ComposerState) {
        val draft = current.selected?.takeIf { it.state == OutgoingState.DRAFT && !outbox.owns(it.id) } ?: return
        operate {
            val account = checkNotNull(it.account)
            store.delete(account, draft.id)
            discardCopy(account, draft.id)
            reload(it, null).copy(closed = true)
        }
    }

    private fun handleFiling(event: ComposerEvent, current: ComposerState): Boolean {
        when (event) {
            ComposerEvent.SentSettings -> {
                uiState = current.copy(showSentSettings = !current.showSentSettings)
                if (!current.showSentSettings) current.account?.let(::refreshSentFolders)
            }

            is ComposerEvent.SentFolder -> if (!current.dirty) {
                operate {
                    checkNotNull(sentFolders).configure(checkNotNull(it.account), event.folder)
                    reload(it, it.selected?.id)
                }
            }

            else -> return false
        }
        return true
    }

    /**
     * The Sent folders and target are read when the draft loads, which can be before the first folder-list refresh
     * of the account; opening the settings reads them again so they show the store as it is now.
     */
    private fun refreshSentFolders(account: AccountId) {
        val sent = sentFolders ?: return
        scope.launch {
            val read = withContext(Dispatchers.IO) { runCatching { sent.folders(account) to sent.target(account) } }
            val (folders, target) = read.getOrNull() ?: return@launch
            val now = state.value
            if (now.account == account) uiState = now.copy(sentFolders = folders, sentTarget = target)
        }
    }

    private fun cancel(current: ComposerState) {
        if (current.busy && current.canCancel) {
            activeOperation?.cancelIn(scope)
            uiState = current.copy(cancelling = true, notice = "Cancelling… Waiting for the saved outcome.")
        }
    }

    private fun navigate(event: ComposerEvent, current: ComposerState) {
        when (event) {
            is ComposerEvent.Resume -> if (!current.dirty) {
                operate {
                    check(manager.findById(event.request.account) != null)
                    reload(ComposerState(manager.findAll(), account = event.request.account), event.request.id)
                        .copy(notice = event.request.notice)
                }
            }

            is ComposerEvent.Account -> if (!current.dirty) {
                operate {
                    check(manager.findById(event.id) != null)
                    reload(ComposerState(manager.findAll(), account = event.id), null)
                }
            }

            is ComposerEvent.Open -> if (!current.dirty) operate { reload(it, event.id) }

            is ComposerEvent.Write -> operate { write(it, event.account) }

            ComposerEvent.Discard -> discard(current)

            ComposerEvent.New -> if (!current.dirty) {
                operate {
                    val account = checkNotNull(it.account)
                    val draft = store.create(account)
                    reload(it, draft.id)
                }
            }

            ComposerEvent.Back -> back(current)

            else -> Unit
        }
    }

    /** From an open draft back closes the composer; from an Outbox message it goes back to the Outbox list. */
    private fun back(current: ComposerState) {
        val selected = current.selected
        when {
            selected == null -> if (!current.dirty) uiState = current.copy(closed = true)
            outbox.owns(selected.id) || selected.state != OutgoingState.DRAFT -> operate { reload(it, null) }
            else -> operate { leave(it) }
        }
    }

    /** Thunderbird's Write opens a new message at once, from the given account or else the default (first) one. */
    private fun write(current: ComposerState, requested: AccountId?): ComposerState {
        val saved = saveDraft(current)
        val accounts = manager.findAll()
        val account = requested?.takeIf { manager.findById(it) != null } ?: accounts.firstOrNull()?.id
            ?: return saved
        val draft = store.create(account)
        return reload(ComposerState(accounts, account = account), draft.id)
    }

    private fun change(field: ComposeField, value: TextFieldValue) {
        val current = state.value
        if (current.selected?.state != OutgoingState.DRAFT) return
        uiState = current.copy(
            fields = current.fields + (field to value),
            ccBcc = if (field == ComposeField.CC || field == ComposeField.BCC) {
                current.ccBcc.reconciled(
                    if (field == ComposeField.CC) value.text else "",
                    if (field == ComposeField.BCC) value.text else "",
                )
            } else {
                current.ccBcc
            },
            dirty = true,
            edited = true,
            notice = null,
        )
        autosave?.cancel()
        autosave = scope.launch {
            delay(AUTOSAVE_DELAY_MS)
            val snapshot = state.value
            try {
                val saved = withContext(Dispatchers.IO) { writes.withLock { saveDraft(snapshot) } }
                val latest = state.value
                if (latest.selected?.id == snapshot.selected?.id) {
                    uiState = latest.copy(
                        selected = saved.selected,
                        items = saved.items,
                        dirty = latest.fields != snapshot.fields,
                        notice = "Draft saved",
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                uiState =
                    state.value.copy(notice = "Draft could not be saved. Keep this screen open and retry.")
            }
        }
    }

    private fun send(retry: Boolean, acknowledge: Boolean) {
        val operation = MailOperation()
        operate(operation) { current ->
            val account = checkNotNull(current.account)
            val id = checkNotNull(current.selected).id
            if (!outbox.owns(id)) return@operate reload(current, id)
            val notice = outbox.send(account, id, operation, retry, acknowledge)
            reload(current, id).copy(notice = notice)
        }
    }

    private fun handleAttachment(event: ComposerEvent): Boolean {
        when (event) {
            is ComposerEvent.Attach -> operate {
                attach(it, listOf(ImportedFile(event.name, event.mimeType, event.data)))
            }

            is ComposerEvent.AttachFiles -> operate { attach(it, event.files) }

            is ComposerEvent.RemoveAttachment -> operate { removeAttachment(it, event.id) }

            is ComposerEvent.Share -> operate { share(it, event.files) }

            else -> return false
        }
        return true
    }

    /** Links into the app: a `mailto:` draft, or the Outbox of the account whose send failed. */
    private fun handleLink(event: ComposerEvent): Boolean {
        when (event) {
            is ComposerEvent.Mailto -> operate { mailto(it, event.seed) }
            is ComposerEvent.ShowOutbox -> operate { showOutbox(it, event.account) }
            else -> return false
        }
        return true
    }

    /** A `mailto:` link starts a new draft (never touching the open one, which is saved first) with its fields. */
    private fun mailto(current: ComposerState, seed: ResponseSeed): ComposerState {
        val saved = saveDraft(current)
        val account = saved.account ?: manager.findAll().firstOrNull()?.id ?: return saved
        val draft = store.create(account, seed)
        return reload(ComposerState(manager.findAll(), account = account), draft.id)
    }

    private fun showOutbox(current: ComposerState, account: AccountId): ComposerState {
        val saved = saveDraft(current)
        if (manager.findById(account) == null) return saved
        return reload(ComposerState(manager.findAll(), account = account), null)
    }

    private fun attach(current: ComposerState, files: List<ImportedFile>): ComposerState {
        val saved = saveDraft(current)
        val selected = saved.selected
        val account = saved.account
        if (selected?.state != OutgoingState.DRAFT || account == null) return saved
        val failed = files.count { file ->
            try {
                store.attach(account, selected.id, file.name, file.mimeType, file.data)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
        }
        val notice = if (failed == 0) null else "$failed file(s) could not be attached. They may be empty or too large."
        return reload(saved, selected.id).copy(notice = notice, edited = true)
    }

    /** Files shared into the app start a new draft (never touching the open one) with the files attached. */
    private fun share(current: ComposerState, files: List<ImportedFile>): ComposerState {
        val saved = saveDraft(current)
        val account = saved.account ?: manager.findAll().firstOrNull()?.id
        if (account == null || files.isEmpty()) return saved
        val draft = store.create(account)
        val failed = files.count { file ->
            runCatching { store.attach(account, draft.id, file.name, file.mimeType, file.data) }.isFailure
        }
        val notice = if (failed == 0) null else "$failed shared file(s) could not be attached."
        return reload(ComposerState(manager.findAll(), account = account), draft.id).copy(notice = notice)
    }

    private fun removeAttachment(current: ComposerState, id: String): ComposerState {
        val saved = saveDraft(current)
        store.removeAttachment(checkNotNull(saved.account), checkNotNull(saved.selected).id, id)
        return reload(saved, checkNotNull(saved.selected).id).copy(edited = true)
    }

    /** An explicit save also files the draft in the account's Drafts folder, where the shared engine is on. */
    private fun mirrored(saved: ComposerState): ComposerState {
        val selected = saved.selected?.takeIf { it.state == OutgoingState.DRAFT }
        val account = saved.account?.let(manager::findById)
        if (selected == null || account == null) return saved
        val identity = identityStore?.list(account)?.getOrNull(saved.identity)?.identity
        val stored = runCatching { outbox.saveDraftCopy(account, selected.id, identity) }.getOrDefault(false)
        return if (stored) saved else saved.copy(notice = "Draft saved on this phone only")
    }

    private fun saveDraft(current: ComposerState): ComposerState {
        val selected = current.selected
        if (selected?.state != OutgoingState.DRAFT) return current
        val account = checkNotNull(current.account)
        val saved = store.save(
            account,
            selected.id,
            current.fields.getValue(ComposeField.TO).text,
            current.fields.getValue(ComposeField.SUBJECT).text,
            current.fields.getValue(ComposeField.BODY).text,
            cc = current.fields.getValue(ComposeField.CC).text,
            bcc = current.fields.getValue(ComposeField.BCC).text,
        )
        return current.copy(selected = saved, items = items(account), dirty = false, notice = "Draft saved")
    }

    private fun reload(current: ComposerState, id: String?): ComposerState {
        val account = checkNotNull(current.account)
        val selected = id?.let { lookup(account, it) }
        val same = current.selected?.id == id
        val editable = selected?.takeIf { it.state == OutgoingState.DRAFT && !outbox.owns(it.id) }
        return current.copy(
            items = items(account),
            selected = selected,
            fields = selected?.let {
                mapOf(
                    ComposeField.TO to TextFieldValue(committedRecipientText(it.recipients)),
                    ComposeField.CC to TextFieldValue(committedRecipientText(it.cc)),
                    ComposeField.BCC to TextFieldValue(committedRecipientText(it.bcc)),
                    ComposeField.SUBJECT to TextFieldValue(it.subject),
                    ComposeField.BODY to TextFieldValue(it.body),
                )
            }.orEmpty(),
            dirty = false,
            busy = false,
            notice = null,
            confirmRetry = false,
            emptySubjectNotified = false,
            identities = identitiesOf(account),
            identity = pickedIdentity(account, selected?.id),
            fromChoices = if (editable == null) emptyList() else fromChoices(),
            signature = signatureOf(account, selected?.id),
            ccBcc = (if (current.selected?.id == id) current.ccBcc else CcBccVisibility())
                .reconciled(selected?.cc.orEmpty(), selected?.bcc.orEmpty()),
            quoteMode = quoteModeOf(current, selected, same),
            quoteHtml = editable?.let { store.hasHtmlQuote(it.id) } ?: false,
            edited = same && current.edited,
            closed = false,
            readReceipt = selected?.takeIf { !outbox.owns(it.id) }?.let { store.readReceipt(it.id) } ?: false,
            sentFolders = sentFolders?.folders(account).orEmpty(),
            sentTarget = sentFolders?.target(account),
            // A message in the Outbox is frozen MIME; only the edit buffer has attachment rows.
            attachments = selected?.takeIf { !outbox.owns(it.id) }
                ?.let { store.attachments(account, it.id) }.orEmpty(),
        )
    }

    /** The open draft keeps the quote mode it shows; another draft takes the one it was stored with. */
    private fun quoteModeOf(current: ComposerState, selected: OutgoingMail?, same: Boolean): QuotedTextMode = when {
        selected == null -> QuotedTextMode.NONE
        same && current.quoteMode != QuotedTextMode.NONE -> current.quoteMode
        else -> storedQuotedTextMode(selected)
    }

    private fun storedQuotedTextMode(selected: OutgoingMail): QuotedTextMode {
        val initial = initialQuotedTextMode(selected.body, UtQuoteResources.messageHeaderSeparator())
        val removed = initial != QuotedTextMode.NONE && !outbox.owns(selected.id) &&
            store.quotedTextMode(selected.id) == QuotedTextMode.HIDE
        return if (removed) QuotedTextMode.HIDE else initial
    }

    private fun fromChoices(): List<FromChoice> = manager.findAll().flatMap { account ->
        identitiesOf(account.id).mapIndexed { index, option -> FromChoice(account.id, index, option) }
    }

    private fun items(account: AccountId): List<OutgoingMail> = outbox.list(account) + store.list(account)

    private fun lookup(account: AccountId, id: String): OutgoingMail? =
        if (outbox.owns(id)) outbox.find(account, id) else store.get(account, id)

    private fun identitiesOf(account: AccountId): List<IdentityOption> {
        val owner = manager.findById(account)
        val stored = owner?.let { identityStore?.list(it) }
        return when {
            owner == null -> emptyList()

            stored == null -> listOf(IdentityOption(owner.displayName, owner.address))

            else -> stored.map {
                IdentityOption(it.identity.name, it.identity.email.orEmpty(), it.identity.description)
            }
        }
    }

    /** The identity saved with the draft, as an index into [identitiesOf]; the default when none was saved. */
    private fun pickedIdentity(account: AccountId, draft: String?): Int {
        val owner = manager.findById(account)
        val picked = if (owner != null && draft != null) identityStore?.forDraft(owner, draft) else null
        if (owner == null || picked == null) return 0
        return identityStore?.list(owner)?.indexOfFirst { it.id == picked.id }?.coerceAtLeast(0) ?: 0
    }

    private fun signatureOf(account: AccountId, draft: String?): String? =
        draft?.let { id -> manager.findById(account)?.let { identityStore?.forDraft(it, id) } }
            ?.identity?.let(IdentitySignature::block)

    private fun chooseIdentity(current: ComposerState, index: Int) {
        val bounded = index.coerceIn(0, (current.identities.size - 1).coerceAtLeast(0))
        val account = current.account?.let(manager::findById)
        val draft = current.selected?.takeIf { it.state == OutgoingState.DRAFT }
        val stored = account?.let { identityStore?.list(it) }?.getOrNull(bounded)
        if (draft != null && stored != null) identityStore?.pick(draft.id, stored)
        uiState = current.copy(
            identity = bounded,
            signature = stored?.identity?.let(IdentitySignature::block),
            edited = current.edited || draft != null,
        )
    }

    private fun operate(operation: MailOperation? = null, block: (ComposerState) -> ComposerState) {
        autosave?.cancel()
        val snapshot = state.value
        activeOperation = operation
        uiState =
            snapshot.copy(busy = true, canCancel = operation != null, cancelling = false, notice = null)
        localWorkFailed = false
        val work = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { writes.withLock { block(snapshot) } }
                uiState = result.copy(
                    busy = false,
                    canCancel = false,
                    cancelling = false,
                    notice = if (operation?.cancellationRequested == true) {
                        "Cancellation requested. Review the saved delivery state before another attempt."
                    } else {
                        result.notice
                    },
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                if (operation == null) localWorkFailed = true
                uiState = snapshot.copy(
                    busy = false,
                    canCancel = false,
                    cancelling = false,
                    notice = "Unable to complete the operation. Saved drafts and outbox records are retained.",
                )
            } finally {
                if (activeOperation === operation) activeOperation = null
            }
        }
        if (operation == null) localWork = work
    }

    suspend fun flushForClose(): Boolean {
        while (true) {
            val pending = localWork
            pending?.join()
            if (pending === localWork) break
        }
        autosave?.cancelAndJoin()
        val snapshot = state.value
        if (!snapshot.dirty || snapshot.selected?.state != OutgoingState.DRAFT) {
            val saved = !localWorkFailed
            localWorkFailed = false
            return saved
        }
        return try {
            val saved = withContext(Dispatchers.IO) {
                writes.withLock {
                    val row = store.get(checkNotNull(snapshot.account), checkNotNull(snapshot.selected).id)
                    if (row.state == OutgoingState.DRAFT) saveDraft(snapshot) else snapshot.copy(dirty = false)
                }
            }
            val latest = state.value
            val unchanged = latest.selected?.id == snapshot.selected?.id && latest.fields == snapshot.fields
            if (unchanged) {
                localWorkFailed = false
                uiState =
                    latest.copy(selected = saved.selected, items = saved.items, dirty = false)
            }
            unchanged
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            uiState = state.value.copy(notice = "Draft could not be saved. Keep this screen open and retry.")
            false
        }
    }

    fun flushOnBackground() {
        if (state.value.dirty && !state.value.busy) event(ComposerEvent.Save)
    }

    override fun close() {
        activeOperation?.cancelIn(scope)
        scope.cancel()
    }

    private companion object {
        const val AUTOSAVE_DELAY_MS = 400L
    }
}
