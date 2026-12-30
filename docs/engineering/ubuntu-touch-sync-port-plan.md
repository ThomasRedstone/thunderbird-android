# Ubuntu Touch sync engine port plan

Status: audit and plan only; no code is ported by this document. Audited at branch `feat/ut-sync-plan`.
Rule: Thunderbird's own sync code moves into KMP/JVM-capable modules. App-local code is limited to Ubuntu Touch (UT)
adapters. Nothing here is a rewrite of a Thunderbird feature.

Out of scope: the KMP port of `K9MessageStore`/`LocalStore` on an `androidx.sqlite` wrapper (being done separately).
Section 3 lists only what sync needs from that layer.

## 1. Summary

- The protocol and backend layer is already JVM. `backend:api`, `backend:imap`, `backend:pop3`, `mail:protocols:imap`,
  `mail:protocols:smtp`, `mail:protocols:pop3` and `mail:common` all apply `ThunderbirdPlugins.Library.jvm`. A grep of
  their `src/main` finds only two `androidx.annotation` imports (`ImapStoreSettings.kt`, `FolderType.kt`,
  `Message.java`), which are harmless on the JVM.
- The orchestration layer is Android-only. `MessagingController`, `PendingCommandSerializer`, `PushController`,
  `MailSyncWorker` and `BackendManager` sit in `legacy/core` (`ThunderbirdPlugins.Library.android`). Their dependencies
  `legacy/mailstore`, `legacy/message`, `legacy/di`, `core/android/account` and `core/android/common` are also Android
  library modules.
- `app-ubuntu-touch` bypasses the controller. It drives `ImapBackend` and `SmtpTransport` directly from
  `ForegroundMailSession`, and re-implements the pending-command queue (flags, moves, outbox) with its own SQLite tables.
  That is the main duplication this port should retire.
- The first real work is not the controller. It is extracting the account, listener and notification types the
  controller imports out of Android modules (step 1-3 below).

## 2. Dependency map

Legend: JVM = compiles on the JVM today; AND = Android-only module; MIX = JVM-capable code inside an Android module.

### 2.1 MessagingController (`legacy/core/.../controller/MessagingController.kt`, 3016 lines, AND)

|                                                  Dependency                                                  |                          Where used                          |                                      Class                                       |
|--------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------|----------------------------------------------------------------------------------|
| `android.content.Context` (nullable ctor arg `context`)                                                      | passed to `MessagingListener.checkMailStarted/Finished`      | Android API, vestigial                                                           |
| `android.os.Process.setThreadPriority`                                                                       | controller thread start (line ~174)                          | Android API                                                                      |
| `android.os.SystemClock.sleep`                                                                               | `putCommand` retry (~222)                                    | Android API, replace with `Thread.sleep`                                         |
| `androidx.annotation.VisibleForTesting`                                                                      | annotation only                                              | harmless                                                                         |
| `com.fsck.k9.core.BuildConfig.DEBUG`                                                                         | two debug branches                                           | generated Android constant                                                       |
| `app.k9mail.legacy.di.DI.get(PowerManager)`                                                                  | `checkMail` wake lock (~2505)                                | service locator, replace with ctor arg                                           |
| `com.fsck.k9.K9` statics (`MAX_SEND_ATTEMPTS`, `MANUAL_WAKE_LOCK_TIMEOUT`, `IDENTITY_HEADER`)                | outbox, check mail                                           | global singleton in `legacy/core`                                                |
| `Dispatchers.Main.immediate`                                                                                 | `notificationScope`                                          | needs a JVM main dispatcher (UT already has `JvmMainDispatcher` test)            |
| `LegacyAccount`, `LegacyAccountManager`, `AccountDefaultsProvider`, `DeletePolicy`                           | everywhere                                                   | `core/android/account`, AND                                                      |
| `LocalStore`, `LocalFolder`, `LocalMessage`, `LocalStoreProvider`                                            | ~50 call sites                                               | Java, `ContentValues`/`Cursor`/`SQLiteDatabase`; to be replaced by the KMP store |
| `MessageStoreManager`, `MessageStore` (58 funs), `SaveMessageDataCreator`, `MessageListCache`, `OutboxState` | newer message-store path                                     | `legacy/mailstore` is AND but contains no `android.*` imports (grep: 0); MIX     |
| `NotificationController`, `NotificationStrategy`                                                             | 20+ call sites (new mail, auth error, send failed, fetching) | `legacy/core/notification`, AND                                                  |
| `NotificationManager` + `AuthenticationErrorNotification`                                                    | newer path                                                   | `feature/notification/api`, KMP                                                  |
| `MessagingListener`, `MessagingControllerRegistry`, `MessagingControllerMailChecker`, `MessageReference`     | listener fan-out                                             | `legacy/message`, AND but pure Kotlin/Java (MIX)                                 |
| `BackendManager`                                                                                             | gets `Backend` per account                                   | `legacy/core/backend`, AND only through `LegacyAccount*`                         |
| `FeatureFlagProvider`, `Logger`                                                                              | feature flags, logging                                       | `core/featureflag`, `core/logging`: KMP/JVM                                      |
| `LocalMessageSearch`                                                                                         | search                                                       | `feature/search/implLegacy`                                                      |
| `LocalDeleteOperationDecider`, `LocalMessageUidPrefixProvider`, `OutboxFolderManager`                        | delete/outbox                                                | `feature/mail/*`: check, likely KMP                                              |
| `java.util.concurrent` (PriorityBlockingQueue, thread pool)                                                  | command queue                                                | JVM                                                                              |

LocalStore/LocalFolder methods the controller actually calls (call-site counts): `getFolder` 27, `open` 19,
`getMessage` 9, `fetch` 5, `setFlags` 4, `removePendingCommand` 3, `outboxStateRepository` 3, `changeUid` 3,
`destroyMessages`/`destroyLocalOnlyMessages`/`clearAllMessages` 2 each, and one-offs including `addPendingCommand`,
`pendingCommands`, `getMessagesInThread`, `setFlagForThreads`, `getPersonalNamespaces`, `extractNewMessages`.
`messageStore.*` calls: `saveLocalMessage`, `moveMessages`, `copyMessages`, `getMessageServerId(s)`, counts,
`setStatus`, `setVisibleLimit`, `setNewMessageState`, `clearNewMessageState`, `compact`.

JVM-capable already: the sync algorithm itself (command queue, `synchronizeMailboxSynchronous`, outbox send loop, move
and delete logic) has no Android dependency other than the rows above. Roughly five lines are Android-specific.

### 2.2 Pending commands

|                File                | Lines |                                               Dependencies                                                |                 Status                 |
|------------------------------------|-------|-----------------------------------------------------------------------------------------------------------|----------------------------------------|
| `MessagingControllerCommands.java` | 285   | `net.thunderbird.core.common.mail.Flag`, `MessagingException`, `AccountId`, `Preconditions`               | JVM-capable; sits in an Android module |
| `PendingCommandSerializer.java`    | 80    | Moshi, the command classes                                                                                | JVM-capable (Moshi is JVM)             |
| `Preconditions.kt`                 | 31    | none                                                                                                      | JVM-capable                            |
| Persistence                        |       | `LocalStore.addPendingCommand/pendingCommands/removePendingCommand`, JSON in the `pending_commands` table | needs storage interface (section 3)    |
| Legacy SQL migrations              |       | `legacy/storage/.../MigrationTo73.kt`                                                                     | stays with the Android store           |

Commands: `PendingAppend`, `PendingDelete`, `PendingEmptySpam`, `PendingEmptyTrash`, `PendingExpunge`,
`PendingMarkAllAsRead`, `PendingMoveAndMarkAsRead`, `PendingMoveOrCopy`, `PendingReplace`, `PendingSetFlag`. The
serialised JSON format must stay byte-compatible so Android data and tests keep working.

### 2.3 Protocol backends

|             Module              |                                                  Plugin                                                  |                                                                                   Android imports                                                                                    |                                                                                                        Notes                                                                                                         |
|---------------------------------|----------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `backend/api`                   | jvm                                                                                                      | none                                                                                                                                                                                 | `Backend`, `BackendStorage`, `BackendFolder`, `SyncConfig`, `SyncListener`, `BackendPusher`; depends on `feature:account:api`, `feature:mail:account:api`                                                            |
| `backend/imap`                  | jvm                                                                                                      | none                                                                                                                                                                                 | `ImapBackend`, `ImapSync` (779), `ImapBackendPusher`, `ImapFolderPusher`, `BackendIdleRefreshManager`, Command* classes; seams: `SystemAlarmManager`, `ImapPushConfigProvider`, `PowerManager`, `IdleRefreshManager` |
| `backend/pop3`                  | jvm                                                                                                      | none                                                                                                                                                                                 | `Pop3Backend`, `Pop3Sync` (682)                                                                                                                                                                                      |
| `backend/jmap`                  | n/a                                                                                                      | not audited; not needed (UT supports IMAP/SMTP first)                                                                                                                                |                                                                                                                                                                                                                      |
| `mail/protocols/imap,smtp,pop3` | jvm                                                                                                      | none (one annotation)                                                                                                                                                                | sockets via `TrustedSocketFactory`, OAuth via `OAuth2TokenProvider`; both interfaces are already implemented on UT (`JvmTrustedSocketFactory`, `CoordinatedOAuth2TokenProvider`)                                     |
| `backend/api` storage contract  |                                                                                                          | `BackendStorage`/`BackendFolder` (about 20 funs)                                                                                                                                     | Android impl: `K9BackendStorage`, `K9BackendFolder`, `K9BackendStorageFactory` in `legacy/core/mailstore`; UT impl: `PersistentBackendStorage`                                                                       |
| Backend wiring                  |                                                                                                          | `legacy/common/.../backends/ImapBackendFactory.kt` needs `Context`, `LegacyAccountManager`, `RealOAuth2TokenProvider(context, ...)`, `AndroidAlarmManager`, `AccountImapStoreConfig` | AND; the factory logic is portable, the four Android types are adapters                                                                                                                                              |
| Koin                            | `BackendsDiModule.kt`, `ControllerDiModule.kt` (93 lines), `ControllerPushDiModule.kt`, `JobDiModule.kt` | Koin is KMP; modules reference Android types                                                                                                                                         | split per-platform                                                                                                                                                                                                   |

Already proven on JVM: `app-ubuntu-touch` constructs `ImapBackend`, `DefaultImapStoreFactory` and `SmtpTransport` and
runs them against GreenMail in tests. `backend:imap` unit tests (`ImapSyncTest`) are plain JVM tests.

### 2.4 How sync is driven

|          Driver           |                                                 File                                                  |                                                                 Android dependency                                                                 |                                    JVM status                                     |
|---------------------------|-------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------|
| Manual / foreground check | `MessagingController.checkMail`, `synchronizeMailbox`                                                 | wake lock via `DI`, `Context`                                                                                                                      | portable after step 4                                                             |
| Periodic poll             | `job/MailSyncWorker.kt`, `MailSyncWorkerManager.kt`, `K9JobManager`, `K9WorkerFactory`                | WorkManager, `ContentResolver`                                                                                                                     | Android only; keep as the Android driver. On UT, replace with a scheduler adapter |
| Push                      | `controller/push/PushController.kt`, `AccountPushController(Factory)`, `AccountBackendPusherCallback` | `PushController` takes Android `AutoSyncManager`, `BootCompleteManager`, `AlarmPermissionManager`, `PushServiceManager`; logic is plain coroutines | split into pure logic + 4 platform seams                                          |
| Push transport            | `backend/imap/ImapBackendPusher`, `ImapFolderPusher`, IDLE                                            | none; needs `SystemAlarmManager`, `IdleRefreshManager`, `PowerManager`                                                                             | JVM                                                                               |
| Foreground service        | `PushService.kt`, `BootCompleteReceiver.kt`, `PushServiceManager`                                     | Android Service/Receiver                                                                                                                           | Android only                                                                      |
| Connectivity              | `ConnectivityManager` from `core/android/network`                                                     | Android                                                                                                                                            | needs KMP interface                                                               |

## 3. What sync needs from storage (interface list only)

Do not plan the store; expect these surfaces from the parallel work.

1. `MessageStore` (existing interface, 58 funs): used by `MessagingController` and `K9BackendFolder`.
2. `BackendStorage` / `BackendFolder` / `BackendFolderUpdater` (about 20 funs) for protocol sync.
3. Pending command table: `addPendingCommand`, `pendingCommands`, `removePendingCommand`, per account, ordered.
4. Outbox state repository: `outboxStateRepository` (send attempts, last failure, state).
5. Folder operations the controller uses today via `LocalFolder`: open by id, `fetch`, `setFlags`, `changeUid`,
   `destroyMessages`, `destroyLocalOnlyMessages`, `clearAllMessages`, `getMessageUidById`, `extractNewMessages`.
6. Thread operations: `getMessagesInThread`, `setFlagForThreads`.
7. Transactions with unique-identity guarantees for UID changes after `APPEND`.
   Where the new store does not offer 5-6 on `MessageStore`, a thin interface `SyncLocalStore` is needed. Request it from
   the storage work in step 1 rather than reimplementing it.

## 4. What app-ubuntu-touch does for sync today

Foreground only. There is no push, no WorkManager equivalent and no `MessagingController`. Evidence:

- `ForegroundMailSession.kt` (295 lines): builds `ImapBackend` with `ForegroundOnlyPlatform` (a `PowerManager`,
  `IdleRefreshManager`, `ImapPushConfigProvider` that errors if a timer is requested); KDoc says "No push API is exposed".
- `LiveMailRepository.kt` (`PersistentLiveMailRepository`): `refresh`, `download`, `syncQueuedFlags`, `changeFlag(s)`.
- `PersistentBackendStorage`/`PersistentBackendFolder` implement `BackendStorage`/`BackendFolder` over
  `MailDatabase` (SQLite via `androidx.sqlite.bundled`, tables `accounts`, `servers`, `folders`, `messages`, `flags`,
  `metadata`, `pending_flags`, `outgoing`, `sent_copies`, `sent_settings`).
- Own queues replacing `PendingCommand`: `PendingFlagStore` (flags, UIDVALIDITY-guarded), `MailMoveStore` +
  `MailMoveOperations` (move/copy with unknown-outcome state), `OutgoingMailStore` (draft to queued to sending to
  sent/uncertain, with duplicate-risk acknowledgement), `SentCopyStore`.
- `UtAccountManager` implements the new KMP `AccountManager<UtMailAccount>` and `AccountRepository`, not
  `LegacyAccountManager`. This is the biggest model mismatch with `MessagingController`.
- Platform glue already present: `JvmTrustedSocketFactory`, `CoordinatedOAuth2TokenProvider`, `OAuthTokenCoordinator`,
  `DbusSignonClient`, `CredentialStore`/`ChunkedCredentialStore`, `MailWindowLifecycle`, `Main.kt` (Koin).

The user-visible safety behaviours (move unknown state, duplicate-send risk, UIDVALIDITY checks) are documented
requirements. Replacing these queues must preserve them or be an explicit decision; see risks.

## 5. UT adapter list

Local code for the port is limited to these, each implementing a Thunderbird interface:

|                           Adapter                           |                                      Implements                                       |                                  Replaces / reuses                                  |
|-------------------------------------------------------------|---------------------------------------------------------------------------------------|-------------------------------------------------------------------------------------|
| `UtSyncAccount` mapper                                      | account view the controller needs (see step 2)                                        | `UtMailAccount`, `UtAccountManager` stay the owners                                 |
| `UtBackendStorageFactory`                                   | `BackendStorageFactory`                                                               | `PersistentBackendStorage` (kept until KMP store lands)                             |
| `UtImapBackendFactory`                                      | `ImapBackendFactory` (shared logic from step 3)                                       | `ForegroundMailSessionFactory.open`                                                 |
| `JvmTrustedSocketFactory`, `CoordinatedOAuth2TokenProvider` | `TrustedSocketFactory`, `OAuth2TokenProvider`                                         | already exist                                                                       |
| `UtPowerManager`                                            | `PowerManager`/`WakeLock`                                                             | `ForegroundOnlyPlatform` (real wake lock via the UT keep-awake mechanism, TBD)      |
| `UtIdleRefreshManager` + `UtAlarmManager`                   | `IdleRefreshManager`, `SystemAlarmManager`                                            | `ForegroundOnlyPlatform`; JVM timer, timers do not run while suspended              |
| `UtPushConfigProvider`                                      | `ImapPushConfigProvider`                                                              | from `UtMailAccount`                                                                |
| `UtNotificationAdapter`                                     | `NotificationController`/`NotificationManager`                                        | Lomiri/Postal notifications; JVM impl of `NotificationModule.jvm.kt` is empty today |
| `UtConnectivity`                                            | KMP connectivity interface (step 7)                                                   | none; read NetworkManager over D-Bus                                                |
| `UtSyncScheduler`                                           | periodic-sync interface (step 8)                                                      | none; replaces `MailSyncWorker`; uses system alarms or a foreground timer           |
| `UtPushRunner`                                              | push start/stop seam of `PushController` (step 7)                                     | replaces `PushService`/`BootCompleteReceiver`                                       |
| `UtFlagQueueMigration`                                      | one-shot import of `pending_flags` and `outgoing` rows into the pending command queue | `PendingFlagStore`, `MailMoveStore`, `OutgoingMailStore` (step 10)                  |
| `JvmMainDispatcher`                                         | `Dispatchers.Main`                                                                    | exists (`kotlinx.coroutines.swing`)                                                 |

## 6. Ordered port steps

Each step is one agent or one PR. Android builds must keep passing; run affected Android tests as well as JVM tests.
Use `gitnexus_impact` before editing any function, and keep `legacy/core` consumers source-compatible with
re-exports or typealiases.

1. **Pure command types to a JVM module.** Move `MessagingControllerCommands.java`, `PendingCommandSerializer.java`,
   `Preconditions.kt` into a new JVM module `legacy/sync-commands` (name tbd), dependencies `core:common`,
   `feature:account:api`, Moshi. Keep package `com.fsck.k9.controller`. Move `PendingCommandSerializerTest` with them
   (JVM). Add a golden-JSON test against the Android serialised form.
2. **Listener and message-reference types to JVM.** Move `MessagingListener`, `SimpleMessagingListener`,
   `MessageReference`, `MessagingControllerRegistry`, `MessagingControllerMailChecker` (`legacy/message/.../controller`)
   into a JVM module. They have no Android imports. Remove the unused `Context` parameter from
   `checkMailStarted/Finished` in a compat-preserving way.
3. **Account contract for sync.** Define the account properties the controller reads (identity of `LegacyAccount`
   fields used in `MessagingController`, `BackendManager`, `ImapBackendFactory`) as an interface in
   `feature/mail/account/api` or similar, implemented by `LegacyAccount` (Android) and `UtMailAccount`. Decide
   in this step whether to move onto `AccountManager<T>` instead. Files: `LegacyAccount.kt`,
   `LegacyAccountManager`, `BackendManager.kt`, `ImapBackendFactory.kt`, `Pop3BackendFactory.kt`.
4. **Remove Android calls from `MessagingController`.** Replace `Process.setThreadPriority` with an injected thread
   factory, `SystemClock.sleep` with `Thread.sleep`, `DI.get(PowerManager)` with a constructor argument, `K9.*`
   statics with an injected `SyncPolicy` (`MAX_SEND_ATTEMPTS`, `MANUAL_WAKE_LOCK_TIMEOUT`, `IDENTITY_HEADER`),
   `BuildConfig.DEBUG` with a flag, nullable `Context` removed. Files: `MessagingController.kt`,
   `ControllerDiModule.kt`. Behaviour-preserving; existing `MessagingControllerTest` must pass unchanged.
5. **Notification seam.** Introduce `SyncNotifier` (the 20 `notificationController.*` calls the controller makes) with
   the Android `NotificationController` as one implementation. Files: `MessagingController.kt`,
   `NotificationOperations.kt`, `NotificationController`, `NotificationStrategy`. Note `feature/notification/api` is
   already KMP; prefer building the seam from it.
6. **Storage seam (consumes the parallel work).** Replace `LocalStore`/`LocalFolder`/`LocalMessage` in
   `MessagingController`, `DraftOperations`, `ArchiveOperations`, `NotificationOperations` with the KMP store
   interfaces (section 3). Largest step; split by operation group: (a) sync/fetch, (b) flags and moves, (c) delete and
   trash, (d) outbox and send, (e) drafts. One PR each; the Android build stays on `LocalStore` through an adapter until
   the KMP store lands everywhere.
7. **Extract JVM `sync` module.** Move `MessagingController` and the controller helpers to the new module
   (`legacy/sync` or `core/sync`) with `ThunderbirdPlugins.Library.jvm` or `kmp`; `legacy/core` keeps a thin Android
   shell and DI module. Split `ControllerDiModule`/`BackendsDiModule` into common and Android Koin modules. Move
   `BackendManager`.
8. **Push and schedule seams.** Split `PushController` into pure logic and four interfaces (`AutoSyncManager`,
   `BootCompleteManager`, `AlarmPermissionManager`, `PushServiceManager`) plus `ConnectivityManager`; define a
   `SyncScheduler` interface that `MailSyncWorkerManager` implements on Android. Move `AccountPushController(Factory)`,
   `AccountBackendPusherCallback`, `PushFolderTrackingRepository` consumers. Files: `controller/push/*`, `job/*`.
9. **Backend factory on JVM.** Move shared logic of `DefaultImapBackendFactory`/`Pop3BackendFactory` and
   `AccountImapStoreConfig`, `ImapServerSettingsExtensions` into `backend/imap` (or a new `backend/factory`), leaving
   `RealOAuth2TokenProvider` and `AndroidAlarmManager` behind as Android adapters. `backend/imap` already has
   `SystemAlarmManager`.
10. **UT adapters and cut-over.** Implement section 5 adapters in `app-ubuntu-touch`; construct the shared
    `MessagingController` in `Main.kt` behind a feature flag; route `LiveMailRepository.refresh` and
    `syncQueuedFlags` through it; migrate and then delete `PendingFlagStore`/`MailMoveStore` sync logic only once the
    safety behaviours are covered by tests in the shared engine.
11. **UT push and scheduling.** `UtPushRunner`, `UtSyncScheduler`, `UtConnectivity`; real wake-lock and notification
    adapters. Needs on-device work and confinement review; separate from 1-10. Foreground checking (`UtForegroundSync`
    over `UtSyncScheduler`) is done; background scheduling and wake locks remain.

Steps 1, 2 and 9 can run in parallel. Step 3 gates 4-7. Step 6 gates 7 and 10.

#### Step 6 inventory and seam (done in `feat/ut-sync-seam`)

Seam: new JVM module `legacy/sync-store` (package `com.fsck.k9.mailstore`) holds `SyncLocalStoreProvider`,
`SyncLocalStore`, `SyncLocalFolder`, `SyncLocalMessage` (abstract class over `MimeMessage`, so a message still goes to
backends as a `Message`; `LocalMessage` extends it), `SyncOutboxStateRepository`, `SyncMessageListCache(Provider)`, and
the moved `OutboxState`/`SendState`. `legacy/core` has the Android implementations (`AndroidSyncLocalStore*`,
`AndroidSyncMessageListCache*`) that delegate to `LocalStore`/`LocalFolder`/`MessageListCache` unchanged. Notification
types (`SyncNotifier`, `NotificationStrategy`) now take the sync types. `SaveMessageDataCreator` lives in the JVM
module `legacy/message-store` and stays as is.

Call sites before the change (`LocalStore`/`LocalFolder`/`LocalMessage`/`localStoreProvider`, `MessageListCache`, outbox
state): `MessagingController` about 215 lines, `DraftOperations` 26, `ArchiveOperations` 6, `NotificationOperations`
0 (it only uses `LocalMessageSearch`).

|         Group          |                                                                                                Call sites                                                                                                |                                                                     Seam members used                                                                      |
|------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------|
| (a) sync/fetch         | `searchRemoteMessagesSynchronous`, `loadSearchResultsSynchronous`, `loadSyncableLocalFolder`, `processPendingCommands`, `ControllerSyncListener`, `checkMail`, `showFetchingMailNotificationIfNecessary` | `getFolder`, `open`, `exists`, `extractNewMessages`, `getMessage`, `getPersonalNamespaces`, pending-command add/list/remove                                |
| (b) flags and moves    | `setFlag*`, `setFlagInCache` family, `moveOrCopy*`, `collectMessagesInThreads`, `markMessageAs*`, `loadMessage*`, `suppressMessages`, `processPendingAppend`                                             | `setFlag`, `setFlagForThreads`, `getFolderIdsAndUids`, `setFlags`, `getMessagesInThread`, `changeUid`, `fetch`, `addPartToMessage`, `SyncMessageListCache` |
| (c) delete and trash   | `deleteMessages*`, `emptySpam`, `emptyTrash`, `clearFolder`, `destroyPlaceholderMessages`, `processPendingDelete`, `processPendingEmptyTrash`                                                            | `destroyMessages`, `destroyLocalOnlyMessages`, `clearAllMessages`, `setFlags(flags, value)`, `getMessages`                                                 |
| (d) outbox and send    | `sendMessage`, `sendPendingMessagesSynchronous`, `sendPendingMessage`, `moveOrDeleteSentMessage`, `handleSendFailure`                                                                                    | `outboxStateRepository` (7 funs), `getFolder`, `fetch`, `getMessages`                                                                                      |
| (e) drafts and archive | `DraftOperations` (save, upload, delete), `ArchiveOperations`                                                                                                                                            | `getLocalStoreOrThrow`, `getFolder`, `getMessage`, `fetch`, `changeUid`, `getMessageUidById`, `destroyPlaceholderMessages`                                 |

Because every group receives its store from the same provider, the type switch is one atomic change in code; the
groups differ only in which seam members they touch.

## 7. Risks

1. **Account model mismatch.** `MessagingController` is bound to `LegacyAccount` (settings, folder roles, delete
   policy, special folders). UT uses `UtMailAccount`. Mapping all of it can balloon; step 3 must be done first and
   measured, otherwise every later step stalls.
2. **Storage dependency.** Steps 6-10 are blocked on the KMP store. Pending commands, outbox state and thread
   operations may not exist in its first cut. Agree the section 3 list with its owner now.
3. **Safety behaviour regression.** UT's own queues carry decisions the legacy controller lacks: UIDVALIDITY guard on
   flag edits, "unknown" move outcome, duplicate-send acknowledgement, sent-copy journal. Legacy `PendingCommand`
   retries and the legacy outbox may be less strict. Do not delete the UT queues until the shared engine has tests
   for these cases.
4. **No background execution on UT.** App suspension and confinement mean JVM timers and IDLE sockets do not run while
   the app is not foreground. Push may need a separate service or Postal/Push-notification route. Treat step 11 as
   research, not a port.
5. **Threading.** The controller assumes `Dispatchers.Main.immediate` and a cached thread pool. On the JVM with Compose
   Desktop this works with `coroutines-swing`, but listener callbacks must not block the UI thread.
6. **Android regressions.** Moves between modules touch the shipped apps (k9mail/thunderbird). Keep package names, keep
   `legacy/core` re-exports, run existing Robolectric tests; `MessagingControllerTest` is Java and large.
7. **Data compatibility.** The serialised command JSON and Koin module IDs must not change. Add golden tests (step 1).
8. **Reuse boundary.** `legacy/*` modules may be frozen by upstream direction (features moving to `feature/*`). Confirm
   the target module location with the upstream architecture ADRs before step 7.
9. **Testing without servers.** Policy: no real mail servers or credentials. Use GreenMail (already in
   `app-ubuntu-touch` test deps) and the in-memory `backend:testing` fakes. OAuth flows are untested on JVM sync.
10. **Not audited.** `backend/jmap`, `legacy/core` `DraftOperations`/`ArchiveOperations` internals, OpenPGP hooks, the
    search path, and `feature/mail/*` KMP status of `OutboxFolderManager` and `LocalDeleteOperationDecider`.
    GitNexus indexes do not include this repo, so this audit used direct source reads and grep only.

