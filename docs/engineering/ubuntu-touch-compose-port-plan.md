# Ubuntu Touch compose port plan

Spike: bring Thunderbird's message compose logic into Kotlin Multiplatform so the Ubuntu Touch (UT)
Compose Desktop app reuses it instead of keeping local copies.

## What UT uses today

`app-ubuntu-touch` has its own compose stack, all local:

- `ComposerScreen.kt`, `ComposerState.kt`, `ComposerViewModel.kt`: Compose Desktop UI and state.
- `OutgoingMailSender.kt`, `OutgoingMailStore`: persistent drafts/outbox and SMTP send via the
  `mail:protocols` and `backend` modules.
- `ResponseDraftFactory.kt`: builds reply, reply-all and forward drafts (recipients, quoting,
  threading headers, subject). Written locally because `RecipientPresenter` needs `LegacyAccount`.
- `MailSignatureStore`: per-account plain-text signature.

## Android compose map

|                                                                    Piece                                                                     |                                          Location (legacy/)                                           |                            Kind                             |                     Move?                      |
|----------------------------------------------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------|-------------------------------------------------------------|------------------------------------------------|
| Reply/forward subject rules                                                                                                                  | `ui/legacy/.../activity/MessageCompose.java` (`processMessageToReplyTo`, `processMessageToForward`)   | Pure logic, inline in an Activity                           | Done: `ResponseSubject`                        |
| Subject stripping (`Re:`, `Fwd:`, list tags)                                                                                                 | `core/.../helper/Utility.java` `stripSubject`                                                         | Pure logic, Java                                            | Yes, next candidate                            |
| Quote prefix, quote header, reply style                                                                                                      | `ui/legacy/.../ui/compose/QuotedMessagePresenter.java`, `core/.../message/quote/*`                    | Mixed: quoting is pure, presenter is View-bound             | Quote helpers yes, presenter no                |
| Recipient parsing and validation                                                                                                             | `core/.../EmailAddressValidator.kt`, `Address` (mail:common), `RecipientPresenter.kt`                 | Validator pure; presenter needs Android and `LegacyAccount` | Validator and reply-target selection yes       |
| Reply-to / reply-all recipient selection                                                                                                     | `ReplyToParser` (core) via `RecipientPresenter.initFromReplyToMessage`                                | Pure logic over `Message`                                   | Yes, once `Message` is available in commonMain |
| Identity selection                                                                                                                           | `MessageCompose.setIdentityFromMessage`, `IdentityHeaderParser.java`, `core.android.account.Identity` | Pure logic over `Identity`                                  | Yes                                            |
| MIME building                                                                                                                                | `core/.../message/MessageBuilder.java` (`SimpleMessageBuilder`, `PgpMessageBuilder`)                  | Pure except attachments, PGP, Android `Context`/URIs        | Plain-text path yes; PGP and attachments later |
| Signature insertion, `MessageCompose` UI, `RecipientView`/`RecipientSelectView`, `MessageContentView`, attachment views, `OpenPgpApiManager` | `ui/legacy`                                                                                           | Android UI                                                  | No: replaced by Compose UI                     |

## What moved

- New KMP module `:feature:mail:message:composer:response` (`commonMain`, no dependencies).
- `ResponseSubject.reply` and `ResponseSubject.forward` carry MessageCompose's rules: drop a German
  `Aw:` prefix, add `Re:`/`Fwd:` only if absent (case-insensitive), null subject becomes empty.
- `MessageCompose` (Android) and `ResponseDraftFactory` (UT) both call them; the inline copy and the
  local `prefix()` are deleted.
- `Utility.stripSubject` is now `SubjectStripper.strip` and `EmailAddressValidator` moved with `git mv`;
  every Android caller points at the shared code and no copy is left. Both carry their own commonTest.
  Behaviour change: reply drops `Aw:` as Thunderbird does.
- Tests: `ResponseSubjectTest` (commonTest) plus the existing `ResponseDraftFactoryTest`.

## Also moved (commonJvm source set of the same module)

- `ReplyToParser` (Kotlin conversion in place; `List-Post` parsing is injected as `ListPostAddresses`
  because `MailTo` needs Android `Uri`), `IdentityHelper`, `ReplyThreading` (In-Reply-To/References,
  extracted from `MessageCompose`), `TextQuoteCreator` and `QuoteDateFormatter`.
- `QuoteResources` is the narrow slice of `CoreResourceProvider` the quote code needs; the Android
  provider extends it.
- Their Robolectric/mock tests stay in `legacy/core` with updated imports; `ReplyThreadingTest` is new.

## Remaining steps, in order

1. Done: `HtmlQuoteCreator` and `InsertableHtmlContent` are in the commonJvm source set (package `net.thunderbird.feature.mail.message.composer.response`). `HtmlQuoteCreator` is now an instance class taking `QuoteDateFormatter`, `QuoteResources` and a `Logger` instead of `DI.get`; `QuotedMessagePresenter` gets it from Koin. `HtmlConverter` and `HTMLTag` were already shared. UT does not use it yet: UT drafts quote the plain-text body only, so there is no HTML body to quote until HTML compose (step 6). A null sent date no longer breaks the HTML quote either.
2. Done: `UserInputEmailAddressParser` (with `NonAsciiEmailAddressException` and `distinctByAddress`) moved from `legacy/ui` into commonJvm, tests included; `RecipientSelectView` uses it from there. UT `OutgoingMailStore.queue` replaced its own `Address.parse` checks with `parseRecipientField` (`MailRecipients.kt`), a thin adapter over the shared parser that rejects any entry the parser drops and de-duplicates by address. Behaviour change in UT: non-ASCII addresses are now rejected as on Android; duplicates are dropped. `ComposerViewModel` holds recipient text only and does no parsing, so it is unchanged.
3. Done: UT `ResponseDraftFactory` now uses `ReplyToParser`, `ReplyThreading`, `TextQuoteCreator` and
   `QuoteDateFormatter`; its local copies are gone. UT supplies only adapters (`UtResponseAdapters.kt`): a
   `LegacyAccount` per UT account, a `List-Post` parser, `QuoteResources` and fixed general settings.
   `IdentityHelper` is not wired yet: UT drafts carry no From identity until the composer has an identity picker.
   Behaviour now follows Android: reply-all keeps case-differing duplicates, forward carries In-Reply-To/References,
   a null sent date no longer crashes `TextQuoteCreator` (fixed in the shared code).
4. Split `MessageBuilder` into a pure plain-text builder and the Android-only attachment/PGP parts.
5. Done (composer UI): new KMP module `:feature:mail:message:composer:ui` (commonMain Compose, commonJvm for address parsing). `IdentityHeaderParser`, `IdentityField` and `QuotedTextMode` moved into `:feature:mail:message:composer:response` (same package; the parser no longer needs `android.net.Uri`), and `IdentityHelper.getIdentityToSwitchTo` is `MessageCompose.setIdentityFromMessage` without the view code. The module holds `IdentityPicker` (the From row), `RecipientChips` with `UserInputRecipientTokenizer` (chips and validity from the shared `UserInputEmailAddressParser`, duplicates collapsed), `CcBccVisibility` (rows appear when they have content or when expanded, and stay) and `QuotedTextToggle` with the pure quote split. UT `ComposerScreen` and `ComposerViewModel` use them; the app-local text-field loop is gone, `RecipientSuggestions` stays as the contact adapter. Limits: UT has one identity per account and does not persist the chosen From yet; chips sit above the existing recipient text field (tap to remove) rather than inline, to keep Maliit key routing unchanged; Android keeps its Views and only uses the moved identity logic.
   5b. Done (identities, send-as, inline chips): `IdentityList`, `IdentityInputValidator`, `IdentitySignature` (the signature is appended after the quote when the message is built, idempotent) and the identity form and list composables are shared (`:feature:mail:message:composer:response` and `:ui`); UT keeps only the SQLite adapter `UtIdentityStore` (side tables created on first use, no schema bump; the first read seeds the default identity from the account and the old signature). The picked identity is stored with the draft; `OutgoingMailStore.queue` takes it and sets From, Reply-To and the signature, and replies and forwards pick the identity the original was sent to (`IdentityHelper`). `RecipientField` shows completed recipients as chips in the same wrapping row as the text input, and the full field text stays the model so Maliit key routing is unchanged; forwards split the quote at the header separator so the quote toggle works there too. Dropped: UT's per-kind (replies, forwards) signature flags, which Thunderbird does not have. Not done: HTML signatures.
6. HTML compose, attachments and PGP.

## Account setup and onboarding gaps

Ubuntu Touch already runs Thunderbird's own `OnboardingNavHost` and `AccountSetupNavHost` (welcome, auto-discovery,
incoming and outgoing server config and validation, special folders, display options, sync options, create account,
permissions). No setup step is an app-local screen. The gaps are in what the host does with the wizard's answers
and in the steps Android only offers.

|                                                                            Gap                                                                             |                                     State                                      |
|------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| Sync frequency, notify, signature, sender name and special folders chosen in the wizard were dropped by `UtAccountCreator`; only the display name was kept | Fixed: `UtWizardOptions` writes them to the stores the settings screens read   |
| Wizard account name (the label) was ignored; the sender name was used as the label                                                                         | Fixed: the label is the account name, then the sender name, then the address   |
| "Messages to display" count has no UT counterpart                                                                                                          | Open: the value is not stored                                                  |
| Thundermail sign-in and QR scan (`AccountSetupRoute.Thundermail*`) are Android-only                                                                        | Open: hidden by `THUNDERMAIL_ONBOARDING_ENABLED` being off, no UT screen       |
| Settings import (file and QR) is Android-only: `isSettingsImportAvailable` is false on JVM                                                                 | Open: needs a file picker adapter (Content Hub) over Thunderbird's import code |
| Permissions step (contacts, notifications) is a no-op on JVM                                                                                               | Not a gap: the step is skipped, the OS grants implicitly                       |
| Account owner name suggestion (`AccountOwnerNameProvider`) returns null                                                                                    | Open: no profile source on UT                                                  |

## Sending, replies and forwards: gap list

When the shared sync engine is on (`shared != null`, the default), sending goes through Thunderbird's
`MessagingController` and its Outbox. The pieces below are what Ubuntu Touch had before and what replaces them.

|                             UT piece                              |                                       Thunderbird counterpart                                       |                                                                                  JVM-usable now?                                                                                   |
|-------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `OutgoingMailStore` (`outgoing` table, state machine)             | Outbox local-only folder plus `outbox_state` table, `MessagingController.sendMessage`               | Yes: controller and `K9MessageStore` are JVM. UT supplies `OutboxFolderManager` and `OutboxStateRepository` adapters (the Android ones use `ContentValues` and `LockableDatabase`) |
| `OutgoingMailSender` (claim, SMTP, finish)                        | `MessagingController.sendPendingMessagesSynchronous` over `backend.sendMessage`                     | Yes. Needs `SyncLocalFolder.fetch` (UT adapter over `K9MessageStore.loadMessage`)                                                                                                  |
| `SessionOutgoingTransport`                                        | `SmtpTransport` inside the engine backend, on the `OperationSockets`                                | Yes, already built by `DefaultImapBackendFactory`                                                                                                                                  |
| `SentCopyStore`, `SentCopyFiler`, `sent_settings`                 | `LegacyAccount.sentFolderId` and `isUploadSentMessages`; `moveOrDeleteSentMessage`, `PendingAppend` | Yes. UT maps its Sent folder choice onto the two account fields                                                                                                                    |
| `OutgoingMailStore.queue` (MIME build, `mail.invalid` Message-ID) | `MessageBuilder.buildHeader` (header part) and `SimpleMessageBuilder`                               | No: both are Android-bound (Activity, AsyncTask, `DI.get`). The header part is pure and needs moving to commonJvm in `:feature:mail:message:composer:response`                     |
| Body, signature and attachment assembly                           | `MessageBuilder` body parts                                                                         | Already shared: `AttachmentParts`, `IdentitySignature`                                                                                                                             |
| `ResponseDraftFactory` (reply, reply-all, forward, attachments)   | `ReplyToParser`, `ReplyThreading`, `TextQuoteCreator`, `QuoteDateFormatter`, `IdentityHelper`       | Already shared (step 3). Forwards keep attachments and In-Reply-To/References                                                                                                      |
| Drafts (`DRAFT` rows in `outgoing`)                               | Drafts folder, `MessagingController.saveDraft`                                                      | Partly: not moved. Drafts stay local until the composer moves (open)                                                                                                               |
| Outbox failure display (`FAILED`, `UNCERTAIN`)                    | `SendState.ERROR`, `RETRIES_EXCEEDED`, `showSendFailedNotification`                                 | Yes. UT captures the failure in `UtSyncNotifier` and shows it in the composer                                                                                                      |
| `ComposerViewModel`, `ComposerScreen`                             | `MessageCompose`, `MessageActions`                                                                  | UI stays UT; it talks to an outbox gateway                                                                                                                                         |

Not moved: drafts in the Drafts folder, HTML bodies, PGP.

Old path: `OutgoingMailStore`, `OutgoingMailSender`, `SentCopyFiler` and the transports remain only for
`shared == null` (the General setting or `MAIL_DEMO_SHARED_SYNC=0`). In shared mode they are used for drafts only,
and to hand old queued mail over once to the Outbox.

### State after the send-path move

- Header building moved: `MessageHeaderBuilder` (commonJvm of `:feature:mail:message:composer:response`) is the one
  header builder. Java `MessageBuilder.buildHeader` delegates to it, so Android behaviour is unchanged.
- Sending: queuing saves the message in Thunderbird's Outbox (a local-only folder, `outbox_state` for its state) and then
  deletes the UT draft. Sending runs only on the user's action: `Operation.sendOutbox` calls
  `sendPendingMessagesSynchronous`, then uploads the Sent copy through Thunderbird's own `PendingAppend`.
- Guarantees kept: the Outbox survives a restart; a failed message stays there as an error with its reason and is not
  sent again until the user retries; an attempt interrupted mid-send (crash) becomes "Delivery unknown" and needs an
  explicit acknowledgement before it is retried; the Message-ID is stable, so nothing is queued twice.
- Sent copy: follows `LegacyAccount.isUploadSentMessages` and `sentFolderId`, which UT maps from its Sent folder choice
  (a choice of "no folder" means no copy). Thunderbird has no special case for servers that file sent mail themselves
  (Gmail), so for those the Sent folder choice should be "no folder"; otherwise the server shows two copies.
- Migration: on first access per account, old `outgoing` rows that were queued, failed, uncertain or sending are moved
  to the Outbox once and removed from the old table; nothing is sent by the hand-over. A row that was plainly queued is
  sendable; every other row becomes an error, and one that may already have been delivered is marked "Delivery
  unknown". Chosen over sending through the old path one last time because it needs no second send path at all and
  cannot send a message the user has not seen again. A Message-ID check covers a crash between the two writes.
- Reply and forward already use the shared `ResponseDraftFactory` (`ReplyToParser`, `ReplyThreading`,
  `TextQuoteCreator`, `QuoteDateFormatter`); forwards keep attachments.
- Still on the old pieces: drafts (`DRAFT` rows), and everything for `shared == null`. HTML bodies and PGP are not moved.

## Composer logic: gap list

The composer screens are Thunderbird's, but `ComposerViewModel`, `MailRecipients.kt` and `RecipientSuggestions.kt` are
app-local. This is each composer behaviour, whose piece it is, and whether Thunderbird's piece runs on the JVM.

|                       Behaviour                       |                                                               UT piece                                                               |                                         Thunderbird piece                                          |                     JVM-usable?                     |                                                                                                                                                                  State                                                                                                                                                                  |
|-------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------|-----------------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Recipient text to addresses, validation, de-duplicate | `parseRecipientField` (thin adapter)                                                                                                 | `UserInputEmailAddressParser`, `distinctByAddress`                                                 | Yes, already moved                                  | Shared                                                                                                                                                                                                                                                                                                                                  |
| Recipient chips and validity                          | none (UI is shared)                                                                                                                  | `RecipientChips`, `UserInputRecipientTokenizer`                                                    | Yes, already moved                                  | Shared                                                                                                                                                                                                                                                                                                                                  |
| Contact suggestions                                   | `RecipientSuggestions.kt` (token under the cursor, insert) over `DbusContactSource`                                                  | `RecipientLoader` and `RecipientSelectView` (Android loaders and Views); `ContactSuggestionSource` | Loader and view: no. The source interface: yes      | UT adapter stays, data source stays `DbusContactSource`                                                                                                                                                                                                                                                                                 |
| Several addresses per contact (AlternateRecipient)    | none                                                                                                                                 | `Recipient.AlternateAddress` in `RecipientSelectView`                                              | No (View-bound)                                     | Open: `ContactSuggestion` carries one address                                                                                                                                                                                                                                                                                           |
| Reply and reply-all recipients                        | `ResponseDraftFactory`                                                                                                               | `ReplyToParser`                                                                                    | Yes, already moved                                  | Shared                                                                                                                                                                                                                                                                                                                                  |
| Identity chosen for a reply                           | `ResponseDraftFactory.identityFor`, `UtIdentityStore` (SQLite)                                                                       | `IdentityHelper.getIdentityToSwitchTo`                                                             | Yes, already moved                                  | Shared                                                                                                                                                                                                                                                                                                                                  |
| Reply header and quoting                              | `ResponseDraftFactory.seed`                                                                                                          | `TextQuoteCreator`, `QuoteDateFormatter`                                                           | Yes, already moved                                  | Shared                                                                                                                                                                                                                                                                                                                                  |
| Quote style, prefix and reply-after-quote             | Ignored: `seed` hard-coded PREFIX and `"> "`, though the account settings screen stores them                                         | `LegacyAccount.quoteStyle`, `quotePrefix`, `isReplyAfterQuote`; `TextBodyBuilder` layout           | Yes (plain values and a layout rule)                | Fixed on this branch: `seed` reads the account's stored values                                                                                                                                                                                                                                                                          |
| Signature placement for reply-after-quote             | `IdentitySignature.appendTo`, or `insertBeforeQuote` when the account has signature-before-quote on and the reply is above the quote | `TextBodyBuilder` puts it before the quote when replying after it                                  | Rule yes, but UT's body is one edited text          | Done: `OutgoingMailStore.signed` splits the body with `splitQuotedText`                                                                                                                                                                                                                                                                 |
| Drafts                                                | `DRAFT` rows in `outgoing` (edit buffer, attachments, identity pick)                                                                 | `MessagingController.saveDraft`, `DraftOperations`, the account's Drafts folder, `deleteDraft`     | Yes: the controller and `K9MessageStore` run on JVM | Mirrored into the Drafts folder on this branch (see below)                                                                                                                                                                                                                                                                              |
| Draft identity header (`X-K9mail-Identity`)           | `IdentityHeaderWriter` (shared, no Android `Uri`) writes it on drafts; `ResponseDraftFactory.draftIdentity` reads it                 | `MessageBuilder.buildIdentityHeader`, `IdentityHeaderParser`                                       | Yes                                                 | Done: name, address, quote style, format, quoted-text mode and a draft-held signature, read and written by `DraftIdentityHeader` and `IdentityHeaderWriter` (shared)                                                                                                                                                                    |
| Reopening a draft that lives only in Drafts           | Opening a Drafts-folder message runs `ResponseMode.EDIT_DRAFT` (`ResponseDraftFactory.openDraft`)                                    | `MessageCompose` loads the draft message                                                           | Parsing yes; the open flow is UI                    | Done: recipients, subject, body, identity, quote style, attachments (`DraftContentReader`, shared) and the HTML part. The composer is text-only, so the HTML part is kept beside the text (`outgoing_draft_extras`) and sent back unchanged while the text is unchanged; once the text is edited it is dropped, since it would be stale |
| Send validation                                       | `OutgoingMailStore.build`: one recipient, no CR/LF                                                                                   | `RecipientPresenter.checkRecipientsOkForSending`, empty-subject prompt                             | Check yes, dialogs no                               | Empty-subject prompt done (Thunderbird's string, the second Send sends)                                                                                                                                                                                                                                                                 |
| Quoted text show/hide                                 | `initialQuotedTextMode` in the shared composer UI                                                                                    | `QuotedMessagePresenter`                                                                           | Pure part already moved; presenter is View-bound    | Shared                                                                                                                                                                                                                                                                                                                                  |
| Auto-save                                             | `ComposerViewModel` 400 ms debounce to the row                                                                                       | `MessageCompose` periodic `saveDraft`                                                              | Scheduling is UI                                    | Stays UT; only explicit saves go to the Drafts folder                                                                                                                                                                                                                                                                                   |
| Cc/Bcc visibility, identity picker state              | `ComposerViewModel` over shared `CcBccVisibility`, `IdentityList`                                                                    | `RecipientPresenter` state                                                                         | Already moved                                       | Shared                                                                                                                                                                                                                                                                                                                                  |

### Drafts in the Drafts folder

The `outgoing` DRAFT row stays the composer's edit buffer: its id keys the attachments and the identity pick, and
Thunderbird's draft id changes on every save. An explicit save (not the 400 ms autosave) also calls
`MessagingController.saveDraft` through `ComposerDraftMirror`, replacing the copy saved last time, and uploads it at
once. Queueing deletes the Drafts copy with `deleteDraft`. The copy has the DRAFT flag, no signature, and may have
no recipient. An account with no Drafts folder keeps the draft on the phone and says so.

Two engine facts this relied on: `UtSyncLocalMessage.delete()` now marks the message deleted as Thunderbird's does (it
destroyed the row, so a replaced draft was never removed from the server), and a change by id needs the folder's
UIDVALIDITY on record, so the first replace or delete syncs the Drafts folder once. Saving offline leaves the upload
queued, and a second offline save before it is sent replaces the queued first copy (the replace does not need the
folder synced, so a failed sync no longer fails the save). Opening a message of the Drafts folder makes a new edit
buffer from it and links it to that message, so the next save replaces it; opening it again reuses the buffer.

## Search: gaps against Thunderbird

Thunderbird searches from the message list. A search field filters the local store with a `LocalMessageSearch`
(sender, to, cc, bcc, subject OR message contents, `SqlWhereClause` over the message store). "Search messages on
server" then calls `MessagingController.searchRemoteMessages`, which stores the results as ordinary messages of the
folder and lists them through the same local search. Failure is reported as `remote_search_error`.

|         Behaviour          |                                  UT before this change                                   |                             Thunderbird                             |                               Plan                                |
|----------------------------|------------------------------------------------------------------------------------------|---------------------------------------------------------------------|-------------------------------------------------------------------|
| Quick search query         | Own literal AND over subject, sender and decoded plain body, one message at a time       | `LocalMessageSearch` OR of sender, to, cc, bcc, subject, contents   | Shared builder in `feature/search`; the store runs the SQL        |
| Where the query runs       | `PersistentLiveMailRepository.search` loads every message and body, filters in memory    | `RetrieveMessageListOperations.getMessages(selection, args)`        | Same store call with `SqlWhereClause` of the shared builder       |
| Search field               | Own field and Search/Clear buttons above the list, only the plain list shown for a query | Toolbar search; the list stays the list                             | Canonical list also shows search results (folder scope)           |
| Empty and placeholder text | UT strings written for UT                                                                | `message_list_empty_search`, `search_action`                        | `ut_search_no_results`, `ut_action_search` already map to these   |
| Server search entry        | Separate screen (`ServerSearchPanel`) with its own results and reader                    | List action `action_remote_search`, results join the list           | Action in the list; results are stored then listed locally        |
| Server search engine       | Direct `ImapStore.search` plus envelope fetch, results never stored                      | `searchRemoteMessages` (backend search, `downloadMessageStructure`) | `UtSharedSync.Operation.searchRemote` in shared mode              |
| Server search failure      | UT sentence                                                                              | `remote_search_error`                                               | Mapped string `ut_remote_search_error`                            |
| Result limit and full text | Fixed 100, caller chooses full text                                                      | `account.remoteSearchNumResults`, `isRemoteSearchFullText`          | The account's own values (engine default)                         |
| Read-only search           | Yes (READ_ONLY open, nothing stored)                                                     | Search sets no flags or moves; opening a result downloads it        | Test that a search leaves flags, folders and the server untouched |
| Scope beyond one folder    | Account, all accounts and Unified Inbox cached search                                    | Search everywhere (`search_everywhere_action`)                      | Kept as is; uses the same query builder per folder                |
| Offline (no shared engine) | Same screens                                                                             | n/a                                                                 | Old `ServerSearch*` path stays only when `shared == null`         |

### Search: what moved and what remains

- Moved from Thunderbird: the quick-search spec (`quickMessageSearch` in `feature/search/impl-legacy`, now also used
  by `MessageHomeActivity`), `SqlWhereClause`, the store query, `searchRemoteMessages`, and the strings
  `search_action`, `message_list_empty_search`, `action_remote_search`, `remote_search_error`.
- UT adapters: `PersistentLiveMailRepository.search` (folder condition plus a fallback to the literal cached search
  when the store cannot run the text), `UtSharedSync.Operation.searchRemote` (listener and cancellation), the
  `SearchOnServer` event and the list action.
- Remains: the account, all-accounts and Unified Inbox searches still use the cached literal search. `ServerSearch*`
  stays only for `shared == null`. The search field is still above the list, not in a toolbar.

