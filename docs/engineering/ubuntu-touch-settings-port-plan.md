# Ubuntu Touch settings port plan

Spike for bringing Thunderbird's settings screens to the Ubuntu Touch (UT) Compose Desktop app. The rule is the same as
for the reader and compose ports: start from Thunderbird's code, move it to Kotlin Multiplatform (KMP), keep UT-only
code to adapters.

## What UT has today

All local to `app-ubuntu-touch`:

- `ui/SignatureSettingsScreen.kt`, `SignatureSettingsViewModel.kt`, `MailSignatureStore.kt`: one plain-text signature per
  account, own SQLite table.
- `ui/AccountSetupScreen.kt` (account editing), `MailFolderRoleControls.kt`/`MailFolderRoleStore.kt` (folder roles),
  `MailSortPreferences.kt` (sort order files). No general settings at all.
- The shared drawer (`DrawerView`) already has a "Settings" entry; UT wired it to the accounts list.

## Thunderbird settings map

|                                            Area                                            |                                       Location                                        |                                                                                                                         Kind                                                                                                                         |                                         Portable?                                          |
|--------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------|
| Setting model (`Setting`, `Settings`, `SettingValue`)                                      | `core/ui/setting/api`                                                                 | KMP Compose                                                                                                                                                                                                                                          | Already shared                                                                             |
| Setting widgets (`DialogSettingView`, items, dialogs)                                      | `core/ui/setting/impl-dialog`, `core/ui/setting/component`                            | Android library, pure Compose + Bolt, no Android APIs in `main`                                                                                                                                                                                      | Yes: moved to KMP (android + jvm)                                                          |
| Per-account settings (general, reading, fetching, sending, search, sync and notifications) | `feature/account/settings/impl` (5000 lines)                                          | Android library: MVI view models and builders are pure Kotlin over `LegacyAccount`, `AccountProfileRepository`; screens use `Activity`, launcher, activity-result avatar picker; strings are Android `R.string` ids through `StringsResourceManager` | Logic and content yes; screens and navigation stay Android; strings need Compose resources |
| Account profile storage                                                                    | `feature/account/storage/legacy` implements `AccountProfileRepository` (`api` is KMP) | Android                                                                                                                                                                                                                                              | UT supplies its own adapter                                                                |
| Legacy account settings                                                                    | `legacy/ui/legacy/.../settings/account` + `res/xml/account_settings.xml` (240 lines)  | `PreferenceFragmentCompat`, XML                                                                                                                                                                                                                      | No. Superseded piece by piece by `feature/account/settings`                                |
| App-wide general settings                                                                  | `legacy/ui/legacy/.../settings/general` + `res/xml/general_settings.xml` (80 keys)    | `PreferenceFragmentCompat`, XML, `GeneralSettingsDataStore`                                                                                                                                                                                          | Screens no. Data yes: `core/preference/api` (KMP) holds the values                         |
| Settings import/export                                                                     | `feature/settings/import`, `legacy/ui/legacy/.../settings/export`                     | Android                                                                                                                                                                                                                                              | Later                                                                                      |
| Debug settings                                                                             | `feature/debug-settings`                                                              | Android                                                                                                                                                                                                                                              | No                                                                                         |

General settings groups in `general_settings.xml`: display (language, theme, fonts, animations), drawer, account list,
message list (density, preview lines, date format, stars, threading, compose button), message view, interaction (swipe,
navigation, confirm), notifications, network, privacy, data collection, debug.
Of these UT can honour: theme, message list density/preview lines/date format/stars/threading, account list, privacy.
Notifications are partly honoured (Quiet Time, lock screen visibility, per account switches, see the notification
slice below). Network (background ops), data collection and debug have no UT meaning and stay hidden.

## Plan

1. This document.
2. Setting widgets to KMP so the shared `Settings` model renders on UT.
3. Move the per-account settings logic and content (`feature/account/settings/impl`) to KMP; Android keeps screens and
   navigation in `androidMain`. Strings move to Compose resources.
4. UT adapters: account profile and legacy account storage over `UtAccountManager`/`AccountSettingsStorage`, a
   settings destination, and a drawer entry.
5. App-wide display settings from `core/preference/api` through the same `Settings` model.
6. Done: UT accounts have identities (`UtIdentityStore`, name, email, signature, signature use, reply-to) with Thunderbird's Manage identities and Edit identity screens behind the Sending page. The old signature screen and view model are gone; `MailSignatureStore` is a read-only source for the one-time migration of the old signature into the first identity.

## Status of the first slice

Moved from Thunderbird unchanged in behaviour (package names kept):

- `core/ui/setting/component` and `core/ui/setting/impl-dialog` are KMP, with dialog strings in Compose resources.
- `feature/account/settings/impl` is KMP. Logic, builders, view models and Content composables are in commonMain, strings are Compose resources, the DI is split into a common JVM core module and an Android module, and the Android screens and navigation stay in androidMain.
- `AccountGeneralSettingsHost` is the one new public entry point. It wraps the shared general settings content with callbacks for the effects that differ per platform.

Ubuntu Touch adapters (new, UT only):

- `UtAccountProfileRepository` stores the name on the account and colour and avatar in a lazily created `account_profile` side table, so the mail schema version is unchanged.
- `UtGeneralPreferences` stores the theme as Thunderbird's `AppTheme`. The window applies it.
- `UtSettingsScreen` renders general settings, the account list and per account settings with `DialogSettingViewProvider`. The drawer settings entry and a Settings navigation button open it.
- Avatar images are refused (no file picker yet), and `MimeTypeResolver` returns null.

Not done:

- Signatures live in identities, as in Thunderbird; there is no separate signature screen.
- Folder roles stay in the mailbox move panel and are only linked in text.
- Notification screens: only the rows UT honours are shown (see the notification slice). Signature, folder-role and OAuth work are out of this slice.
- The display and message list rows in `UtSettingsScreen` are still UT's own rows. Thunderbird has no shared Compose
  display settings screen to move (they are Android preference fragments), so only the stored model is shared. The
  rows keep their values and their keys in `general-settings`.

## Per account screens (second slice)

Moved from Thunderbird: the reading, fetching (and advanced fetching), sending and search Content composables and
view models are used as they are. `AccountSettingsHosts.kt` adds one public host per screen, with optional callbacks
for rows UT has no screen for (incoming and outgoing server, composition defaults, identities); a row whose
callback is null is hidden.

UT adapters: `UtLegacyAccountRepository` serves the view models' `LegacyAccountRepository` over `UtAccountManager`,
and `UtAccountLegacySettings` keeps the changed fields in the `account_legacy_settings` side table (schema version
unchanged). `UtLegacyAccounts` applies the same stored values for the shared sync engine, so a saved setting reaches
the engine; unchanged fields keep the engine defaults. The fetching interval is the old `account_sync` value, so
existing stored intervals carry over; an account without one checks every 15 minutes, Android's default (it used to be
never). `UtAccountCapabilities` says uploads are supported (all UT accounts are IMAP).
Account removal from the shared dialog calls `UtAccountManager.delete`; the side tables are not cleaned yet.

`UtMessageListPreferencesManager` and `UtNotificationPreferenceManager` implement Thunderbird's preference managers
over `general-settings` for density, date format and lock screen visibility.

## Notification slice

Moved out of the Android only code, so both apps share it:

- `QuietTimeChecker` (now `core/common`, same package) decides whether now is inside the Quiet Time window, across
  midnight too.
- `NewMailNotificationRules` and `isSuppressedByQuietTime` (`legacy/sync`) hold the checks `K9NotificationStrategy`
  made: account switch, folder visible and enabled, old, read, chat, own message, contacts only. The strategy now calls
  them, with unchanged behaviour on Android.

UT adapters: `UtNotificationStrategy` asks the shared rules (account "New mail notifications" and "Include outgoing
mail", with the account's own addresses from the identities); `PostalNewMailNotifier` skips posting inside Quiet Time
and when the account switch is off. Quiet Time is stored in `general-settings` under Thunderbird's keys and defaults
(`quietTimeEnabled` off, 21:00 to 7:00, notifications disabled during it only when "Disable notifications" is on);
"Include outgoing mail" is a per account side table, on by default as in Thunderbird.

Shown on UT: Quiet Time, Disable notifications, start and end times (validated as `H:MM`/`HH:MM`), lock screen
visibility, per account New mail notifications and Include outgoing mail. Hidden: delete from notification (no
action), contacts only and chat filtering (no UT contact source or chat headers; the rules take them as off).

The check interval applies while the app is open only: `UtForegroundSync` checks each account's Inbox on it while the
window has focus, and again on return to the app if the last check is two minutes old. Ubuntu Touch suspends
background apps, so new mail while the app is closed is left to push notifications; the settings and setup screens say
the check runs only while the app is open.

Stored but with no effect on UT yet: expunge and delete policy, push folder count and idle refresh, message format,
quote style and prefix, reply after quote, signature stripping, read receipts, upload of sent messages, remote search
result limit, display count, and mark as read on view or delete. Show pictures, polled age and auto-download size
are stored but the reader and engine do not read them from here yet.

## General settings (shared screen)

The root page's Thunderbird rows now come from `feature:settings:general`. Its `GeneralSettingsPreferenceMapping` is
the key mapping the Android `GeneralSettingsDataStore` uses, and `GeneralSettingsDefinitions` builds Thunderbird's
sections and wording from it. Ubuntu Touch backs it with `UtPreferencesGeneralSettingsManager` over the `general-settings`
file, and passes the keys it can honour (`UT_GENERAL_SETTING_KEYS`) so the other rows are not drawn.

Shown: theme, message list density, date format, preview lines (0 to 6, default 2, from the cached preview), stars,
correspondent names (off shows the bare address), contact names and contact pictures (see below), sender above subject,
the background unread indicator, conversation grouping, and the confirmations
for delete and delete starred. Kept as Ubuntu Touch rows in their own section: the lock screen visibility (Ubuntu Touch
wording) and the sync engine choice (`sharedSync`, no Thunderbird equivalent).

Drawer options, stored under Thunderbird's keys (`showUnifiedInbox`, `showStarredCount`, `drawerExpandAllFolder`) and
read by `UtDrawerSource` as its `DrawerConfig`: show unified inbox, show starred count and expand all folders.
Starred counts are the cached flagged messages per folder (deleted ones excluded), summed for the account and the
unified inbox row. The unified inbox defaults to on, because Thunderbird's `UnifiedInboxConfigurator` turns it on at two
accounts and this client has none; it still only appears from two accounts. Starred counts and expand all folders default
as Thunderbird does (off).

Migrated once on first read of the file: `density`, `dateFormat`, `senderAboveSubject` and `showStars` became
`messageListDensity`, `messageListDateTimeFormat`, `messageListSenderAboveSubject` and `messageListStars`, which are
Thunderbird's keys with the same meaning. A value already under the new key wins; the old key is dropped.

### Hidden because Ubuntu Touch cannot honour them yet

- Animations (the UT shell has no animation switch to drive).
- Contact colour and colourize missing pictures: the UT list has no name colouring or generated picture colours to
  switch. (Contact name and contact picture are shown now, see "Contact names and pictures".)
- Message view: fixed-width font, auto-fit width, refile actions: owned by the reader port.
- Volume key navigation, post-remove and post-mark navigation, swipe actions: touch-only or not present in the list.
- Confirmations for discard and delete from notification: those actions do not exist on UT yet. (Spam and mark all
  read are shown: UT has both actions.)
- Confirm delete from notification (`confirmDeleteFromNotification`) stays hidden: UT's Postal notifications have no
  delete action to confirm. Other notification extras with no UT notifier equivalent (sound, vibration, LED, actions)
  stay hidden too.
- Background operations, telemetry, debug logging, language, font sizes, privacy: no UT equivalent (system service,
  no telemetry by policy, system language, fixed type scale).

## Contact names and pictures

`ContactLookup` (core:common) is the platform-neutral read side of Thunderbird's `ContactRepository`; the Android
repository implements it unchanged. On Ubuntu Touch `DbusContactSource` reads the phone address book
(address-book-service on the session bus, the `contacts` policy group the click already has, read only) and serves it
from memory. The list and reader use it for two settings, stored under Thunderbird's keys `showContactName` (default
off) and `showContactPicture` (default on):

- Show contact name replaces the sender's display name with the contact's name when the sender is in the address
  book. A row with several senders is left as it is.
- Show contact picture draws the contact's photo, or the sender's initial when there is none, in the list and the
  reader header. Photos come as `file:` URLs or inline data; inline data is cached under `<cache>/contact-photos`.
  If the book has no photo the monogram stays; if the service is missing, nothing changes.

Not yet checked on a phone: whether address-book-service hands out photos that the confined app can read.
