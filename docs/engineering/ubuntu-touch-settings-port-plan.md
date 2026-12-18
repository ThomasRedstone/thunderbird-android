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
Notification, network (background ops), data collection and debug have no UT meaning and stay hidden.

## Plan

1. This document.
2. Setting widgets to KMP so the shared `Settings` model renders on UT.
3. Move the per-account settings logic and content (`feature/account/settings/impl`) to KMP; Android keeps screens and
   navigation in `androidMain`. Strings move to Compose resources.
4. UT adapters: account profile and legacy account storage over `UtAccountManager`/`AccountSettingsStorage`, a
   settings destination, and a drawer entry.
5. App-wide display settings from `core/preference/api` through the same `Settings` model.
6. Retire UT's own signature screen once signatures are a shared setting (Thunderbird keeps them in identities, which
   UT does not have yet).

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

- Thunderbird has no shared signature screen, so the UT signature screen stays and is linked from the account page.
- Folder roles stay in the mailbox move panel and are only linked in text.
- Sync interval is a placeholder row. Notifications are hidden.
- Display and list options from `core/preference` need a UT implementation of the preference managers.
- Reading, fetching, sending and search account screens are shared code but have no UT bindings yet.

