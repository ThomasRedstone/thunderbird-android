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

`ForegroundMailSession`/`ForegroundMailSessionFactory` and their server-search users (`ServerMailSearch`,
`ServerResultFetch`, `ServerSearchOperations`, `ui/ServerSearchViewModel`, `ui/ServerSearchPanel`,
`ui/ServerSearchScreen`; shared mode already passes no server search), `PendingFlagStore`, `FlagSyncResult` (old
flag sync), `MailMoveRunner`, the journal-submission branches of `PersistentMailMoveOperations`, the non-shared
branches of `PersistentLiveMailRepository`, `CachedMailSearch` and `CachedMessageListBridge` where only the old cache
used them.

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

`sharedSyncEnabled`, `SHARED_SYNC_ENV`, `UtGeneralPreferences.sharedSync` and the setting in `UtSettingsScreen`
disappear with the last non-shared branch.
