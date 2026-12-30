# Ubuntu Touch feature inventory

Updated 2026-12-29 against `feat/ut-integration` at 0.1.90. The order of work is in the
[roadmap](ubuntu-touch-roadmap.md).

Status words:

- **Works**: in daily use on the phone through Thunderbird's code.
- **Partial**: works, with the gap named.
- **Missing**: not on Ubuntu Touch yet.

"Thunderbird code" names what the feature runs on. The UT adapter column names the local code, which should only
cover platform differences.

|              Capability               | Status  |                  Thunderbird code                   |                       UT adapter                       |                                       Gap                                        |
|---------------------------------------|---------|-----------------------------------------------------|--------------------------------------------------------|----------------------------------------------------------------------------------|
| IMAP sync                             | Works   | `backend:imap` `ImapSync`, legacy message store     | `UtSharedSync`, `SyncDiagnosticLog`    | Run-through with a killed sync on the phone                                      |
| Automatic mail check                  | Partial | `job/MailSyncWorker.kt`, `SyncScheduler`            | `UtForegroundSync`, `UtSyncScheduler`, `UtInboxChecks` | While the app is open only; closed-app mail needs the push relay                 |
| SMTP send, Outbox                     | Works   | legacy send path, Outbox                            | `UtOutbox`                                             | —                                                                                |
| Account setup (password)              | Works   | `feature:account:setup`                             | `UtAccountManager`, `SignonCredentialStore`            | —                                                                                |
| OAuth accounts                        | Partial | `feature:account:oauth`, shared refresh engine      | `LomiriOAuthBrowser`, `OAuthProviderRegistry`          | No client IDs registered; registry is empty                                      |
| POP3                                  | Missing | `backend:pop3`                                      | —                                                      | Setup accepts IMAP only                                                          |
| JMAP                                  | Missing | `backend:jmap` (incomplete upstream)                | —                                                      | Waits on upstream                                                                |
| Message list, threads, sort           | Works   | `feature:mail:message:list`                         | `CanonicalMessageList*`                                | —                                                                                |
| Swipe actions, post-remove navigation | Works   | shared general settings                             | `UtSwipeActions`                                       | —                                                                                |
| Unified Inbox                         | Works   | `SearchAccount` unified Inbox                       | `UnifiedInbox`                                         | —                                                                                |
| Search (local and server)             | Works   | `feature:search` quick search, engine remote search | `CachedMailSearch`, `ServerSearchControls`             | —                                                                                |
| Reading plain text and HTML           | Works   | `MessageExtractor`, reader domain                   | `MessageHtmlViewer`, Qt viewer                         | —                                                                                |
| Remote images                         | Works   | `ReaderRemoteContent`                               | `MessageHtmlViewer`                                    | Blocked until the reader allows them                                             |
| Attachments: open, save               | Partial | attachment model                                    | `ContentExportController`, Content Hub                 | Open with another app needs an on-phone check                                    |
| Compose, To/Cc/Bcc, drafts            | Works   | legacy composer model                               | `ComposerScreen`, Maliit bridge                        | —                                                                                |
| Outgoing attachments                  | Partial | MIME builder                                        | `ContentImport` via Content Hub                        | Needs an on-phone check                                                          |
| Reply, reply all, forward             | Partial | `TextQuoteCreator`                                  | `ResponseDraftFactory`                                 | Forwards carry attachments; original HTML not kept (`HtmlQuoteCreator` not used) |
| HTML compose                          | Missing | upstream HTML composer settings                     | —                                                      | After HTML replies                                                               |
| Identities, signatures                | Partial | `Identity`                                          | `UtIdentityStore`                                      | Plain-text signatures only                                                       |
| Read, unread, star, bulk flags        | Works   | `ImapBackend`                                       | `BulkRefile`                                           | —                                                                                |
| Move, archive, delete, copy           | Works   | `ImapBackend`, legacy controller                    | `MailMove*`, `ReaderRefileActions`                     | —                                                                                |
| Folder actions                        | Partial | legacy controller                                   | `FolderActions`                                        | Mark all read and empty Trash/Spam only; no create or rename                     |
| Notifications while open              | Works   | notification model                                  | `NewMailNotifier`, Postal                              | —                                                                                |
| Errors (auth, certificate, send)      | Works   | notification model                                  | `AccountErrorNotifier`, Postal                         | Tapping does not open the right screen yet                                       |
| Notifications while closed            | Partial | —                                                   | `PushRelay`, `ut-mail-push` relay                      | Relay not deployed; app side off until `push-relay.json` exists                  |
| mailto links                          | Missing | upstream mailto parsing                             | —                                                      | url-dispatcher registration and handoff                                          |
| Contacts in recipients                | Works   | recipient model                                     | `DbusContactSource`                                    | —                                                                                |
| Unsubscribe, headers, export EML      | Works   | `ListUnsubscribeHelper`                             | reader menu                                            | —                                                                                |
| Settings: general, account, folder    | Works   | shared settings screens                             | `UtSettingsScreen`, `UtFolderSettingsScreen`           | —                                                                                |
| Settings import/export                | Missing | `SettingsExporter`, `SettingsImporter`              | —                                                      | Needs a Content Hub flow                                                         |
| OpenPGP                               | Missing | OpenPGP API (Android service)                       | —                                                      | Needs a Linux provider design                                                    |
| Widgets                               | Missing | Android widget providers                            | —                                                      | Unread indicator or launcher shortcut instead                                    |

## Not yet measured

- Start-up time to first list over several starts, and peak memory over a day of use.
- Battery use with the push relay.
- Accessibility and screen rotation.

