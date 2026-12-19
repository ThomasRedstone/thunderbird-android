# Ubuntu Touch: retiring the app-local mail path

The Ubuntu Touch app (`app-ubuntu-touch`) now runs on Thunderbird's engine ("shared mode"): `UtSharedSync` wraps
`MessagingController`, the per-account `K9MessageStore` under `thunderbird-store/`, and the Thunderbird Outbox
(`UtOutbox`). This document inventories the app-local classes that served the earlier UT-session sync path and the
demo path, and records what happens to each. It was written before any removal; the status column is updated as the
removal commits land.

Decisions: **keep** (UT adapter, or shared mode still needs it), **migrate** (holds user data; carried into
Thunderbird's stores before the code goes), **remove** (only the old path or the demo uses it).

## Data that must survive

`mail.sqlite` (`MailDatabase`, schema v22) is never deleted. The old message cache tables were already dropped at v21.

|                                                Store                                                 |                                  Holds                                  |                                                                                                                     Fate                                                                                                                     |
|------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `outgoing` rows in state DRAFT (+ `outgoing_attachments`)                                            | Composer drafts. In shared mode they remain the composer's edit buffer. | Kept as is. Startup migration `LegacyDraftMigration` copies every DRAFT row that has no Drafts-folder copy yet into the account's Thunderbird Drafts folder (`draft_mirror` link = migrated mark). Rows are never modified or deleted by it. |
| `outgoing` rows QUEUED/SENDING/FAILED/UNKNOWN                                                        | Unsent mail from the old sender                                         | Already handed to Thunderbird's Outbox by `UtOutbox.handOver` (marker `utOutboxHandedOver`). Kept.                                                                                                                                           |
| `pending_flags`                                                                                      | Queued read/star changes                                                | `LegacyWriteMigration` (rewritten with direct SQL, no `PendingFlagStore`) hands them to the controller once.                                                                                                                                 |
| `mail_moves` QUEUED MOVE rows                                                                        | Queued, never submitted moves                                           | Same migration; handed to the controller, then removed from the journal.                                                                                                                                                                     |
| `mail_moves` WORKING/UNKNOWN/COPY/COMPLETE rows and `mail_move_payloads`                             | Review history and retained payloads                                    | Left on disk untouched. The Move screen keeps showing history.                                                                                                                                                                               |
| `sent_copies`                                                                                        | Per-message Sent copy state of the old sender                           | Left on disk, never read: `SentCopyFiler` is gone and `SentCopyStore` keeps only the Sent folder choice (`sent_settings`).                                                                                                                   |
| `sent_settings`, `signatures`, `folder_roles`, `recipients`, `message_origins`, OAuth, signon tables | Settings and credentials                                                | Kept, still used.                                                                                                                                                                                                                            |

## Inventory

Main-source classes in `net.thunderbird.app.ubuntutouch` (24.6k lines, 187 types in 190 files at the start).

### Remove: demo path

`DemoMailRepository`, `DemoBackendFolder`, `DemoBackendStorage`, `ui/DemoMailScreen`, `ui/DemoMailViewModel`; tests
`DemoMailTest`, `ui/DemoMailScreenTest`. Nothing else references them (the `mail-demo` strings are the app id).

### Remove: old composer send path

`OutgoingMailSender`, `SessionOutgoingTransport` (`OutgoingTransport`), `SentCopyFiler`, `SentCopyTransport`,
`SessionSentCopyTransport`, the non-shared branches of `ui/ComposerViewModel` and of `OutgoingMailStore`
(`queue`, `claim`, `finish`, `retry`, `cancelQueued`). Sending, retry and the Sent copy are Thunderbird's.

**Done.** The composer always queues into Thunderbird's Outbox and sends at once (`ComposerOutbox`, a required
constructor argument of `ComposerViewModel`). `SentCopyStore` lost its per-message state (`SentCopyState`,
`SentCopyClaim`, `claim`, `finish`, `status`) and `ForegroundMailSession` lost `send` and `saveSentCopy`. Rows already
in `sent_copies` and any QUEUED/SENDING/FAILED/UNKNOWN `outgoing` rows stay on disk; `handOverCandidates`/`handedOver`
still move the latter into the Outbox. Tests: the old sender's retry and rejection cases are deleted (the engine owns
them); the user-visible Send, draft, attachment, identity, cancel and uncertain-delivery cases run against
`FakeComposerOutbox` (view model) or GreenMail with the real stores (`SharedSendPathTest`, STARTTLS, OAuth, cancellation).

### Remove: old sync path

`ForegroundMailSession`/`ForegroundMailSessionFactory`, `PendingFlagStore`, `MailMoveRunner` (with `AccountHandoff`,
`MailMoveTransport`, `SessionMailMoveTransport`), `BulkRefile`, `ServerMailSearch`, `ServerResultFetch`,
`ServerSearchOperations`, `ui/ServerSearchViewModel`, `ui/ServerSearchPanel`, `ui/ServerSearchScreen`, and the
non-shared branches of `PersistentLiveMailRepository` and `PersistentMailMoveOperations`.

**Done.** `PersistentLiveMailRepository` and `PersistentMailMoveOperations` take the `UtSharedSync` engine as a required
argument and run `LegacyWriteMigration` before the first use of an account. Search on the server is Thunderbird's
(`ui/ServerSearchControls`: the button and failure text under the local list). `PreviewImapConfig` moved out of
`ForegroundMailSession` because the engine's validity store still uses it. `FlagSyncResult` stays under the name
`QueuedSyncResult` (it is the count the sync-all path reports, not old-path state). The Move screen keeps the
journal view of earlier moves and the "Cancel queued operation" button; Verify, Sync destination, Submit, Retry and
Reconcile are gone. Left on disk and unused by new code: `pending_flags` rows the migration refused (another mailbox
generation), `mail_moves` WORKING/UNKNOWN rows and payloads, `sent_copies`. The write methods of `MailMoveStore`
(`enqueue`, `claim`, `finish`) and `MailMovePayloadStore`'s writers have no caller in main now and go in a later pass
with the tables. Tests: the old session, bulk-refile, server-search and journal-runner cases are deleted (the engine
owns them; GreenMail `SharedSyncCutoverTest` covers refresh, flags, moves, search on the server and the legacy
hand-over). `ConfinedMoveProtocolProbe` is deleted (it drove the old move runner; `ubuntu-touch-device-protocol.md` and
`ubuntu-touch-m2-evidence.md` still describe it as history). `ConfinedProtocolProbe` and `ConfinedSearchProbe` now drive
the shared engine; the search probe lost its flag-change step, because a flag change through Thunderbird's engine needs
the server and credentials and is no longer a local-only write. Repository tests build the real engine over the real stores with `localRepository`/`fixtureEngine`.

### Keep: UT adapters and shared-mode support

`UtSharedSync`, `UtOutbox`, `UtMessageStoreProvider`, `UtStoreAdapters`, `UtSyncLocalStore`, `UtSyncScheduler`,
`UtSyncPlatformDiModule`, `UtAccountManager`, `UtMailAccount`, `UtIdentityStore`, `UtDrawerSource`, `StoreMailReads`,
`MailRuntime` (`initializeMailRuntime`, `engineLogger`), `ComposerDraftMirror`, `ComposerOutbox`,
`SharedComposerOutbox`, `OutgoingMailStore` (edit buffer, attachments, hand-over), `OutgoingDraftExtras`,
`ResponseDraftFactory`, `MailMoveStore` (history in the Move screen), `MailMovePayloadStore`, `MailFolderRoleStore`,
`MessageOriginStore`, `SentCopyStore` (Sent folder choice only), `NewMailNotifier`, all OAuth, credential, signon,
Content Hub, D-Bus, Maliit, keyboard, settings, HTML viewer, export/import, and the Compose screens for the canonical
message list, reader, composer and settings.

### Mode switch

**Done.** `sharedSyncEnabled`, `SHARED_SYNC_ENV` (`MAIL_DEMO_SHARED_SYNC`), `UtGeneralPreferences.sharedSync`/
`SHARED_SYNC_KEY` and the Sync engine row in `UtSettingsScreen` are gone. A `sharedSync=` line already in a user's
general-settings file is ignored and kept, like any unknown key. Stale comments in `UtSharedSync` and the compose port
plan that described a fallback to the old path are corrected.
