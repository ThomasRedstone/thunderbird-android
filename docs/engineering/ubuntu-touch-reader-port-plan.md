# Ubuntu Touch message reader port plan

Spike result for bringing Thunderbird's message reader to the Ubuntu Touch (UT) app. The rule is the same as for the
drawer and setup wizard: start from Thunderbird's code, move it to Kotlin Multiplatform (KMP), keep UT-only code to
adapters.

## Android reader map

All under `legacy/ui/legacy` (`com.fsck.k9.ui.messageview`, `com.fsck.k9.view`).

|                               Piece                                |                                        Today                                         |                        Portable?                        |
|--------------------------------------------------------------------|--------------------------------------------------------------------------------------|---------------------------------------------------------|
| `MessageViewFragment` (1300 lines), `MessageViewContainerFragment` | Android fragments: menus, intents, permissions, cursor/pager                         | No. UT has its own screen host and actions.             |
| `MessageTopView`, `MessageContainerView`                           | XML + Android `WebView`                                                              | No. UT keeps the Qt HTML viewer process for bodies.     |
| `MessageHeader.java`, `message_view_header.xml`                    | XML views                                                                            | Layout no; its text decisions yes (see below).          |
| `RecipientNamesView`, `RecipientLayoutCreator`                     | custom Views                                                                         | Layout no; name selection yes.                          |
| `MessageViewRecipientFormatter`                                    | Android: contact lookup, `Spannable` colour                                          | Name rules moved (below); contact lookup stays Android. |
| `DisplayRecipientsExtractor`                                       | Android types (`Message`, `LegacyAccount`)                                           | Selection rule moved (below).                           |
| `AttachmentView.java`, `message_view_attachment.xml`               | XML                                                                                  | No.                                                     |
| `AttachmentListModalBottomSheet`                                   | Compose, Android                                                                     | Candidate once it drops Android types.                  |
| `feature/mail/message/reader/api`                                  | KMP Compose: `MessageReaderPage`, `AttachmentUiItem`, `AttachmentCard` (androidMain) | Already shared; UT uses `MessageReaderPage`.            |
| `feature/mail/message/reader/impl`                                 | KMP: view model, bottom sheet, CSS providers                                         | Partly shared; not yet used by UT.                      |

No reader layout is Compose today except the attachment bottom sheet and the `reader/api` module.

## What UT used before this change

`LiveMailScreen.CachedReader` fills `MessageReaderPageContent` (subject, sender, body, flags, attachments) from
`LiveMailRepository.content`. The sender was `Address.toString()` ("Name <addr>"), with no recipients. Bodies:
`MessageHtmlViewer` (Qt viewer process) for HTML, `PlainTextBody` for text. Attachments: `MailAttachmentInfo` and
`MailReaderAttachments` map to `MessageReaderAttachment` (name and MIME type only).

## What moved in this slice

`feature/mail/message/reader/api/.../domain/ReaderRecipients.kt` (commonMain):

- `ReaderRecipientFormatter`: personal name versus address, "me" text, spoofed-name rejection (a display name holding
  an address is dropped unless the `@` follows `(`). This is the logic of `RealMessageViewRecipientFormatter`.
- `extractDisplayRecipients`: own identity first as "me", then To/Cc/Bcc in order, truncated to a maximum, with a
  "+N" count. This is the logic of `DisplayRecipientsExtractor`.
- `ReaderAddress` is a plain value type, so the module needs no `mail/common` dependency.

Consumers:

- Android: `RealMessageViewRecipientFormatter.buildDisplayName` now delegates to the shared formatter (existing
  `MessageViewRecipientFormatterTest` and `DisplayRecipientsExtractorTest` pass unchanged).
- UT: `MailRecipients.kt` reads From/To/Cc/Bcc from the cached message; the reader shows the parsed sender name and a
  "To: me, Alice, +2" line (`MessageReaderPageContent.recipients`).

Tests: `ReaderRecipientsTest` (commonTest, run by `:feature:mail:message:reader:api:jvmTest`) and
`MailRecipientsTest` (app).

## Also moved (second round)

- `extractDisplayRecipients` is now generic over address and name types; Android `DisplayRecipientsExtractor`
  delegates to it, so there is one selection loop.
- `ReaderDateStyle.kt`: which date parts to show (`readerDateStyle`) and ISO text. Android `RelativeDateTimeFormatter`
  maps the style to `DateUtils` flags; UT maps it to `java.time` patterns. The reader shows the sent date.
- `AttachmentUiItems.kt`: `toAttachmentUiItem` picks the item kind. Android `DefaultAttachmentViewInfoMapper`
  delegates; UT adapts cached attachments and `MessageReaderPageContent.attachments` is now `AttachmentUiItem`
  (`MessageReaderAttachment` is gone).
- `expandedRecipientGroups` and a "Show all recipients" toggle in `MessageReaderPage`. Android's header has no
  expanded list to repoint (it opens the headers screen), so only UT uses this today.

## Also moved (third round)

- Reply rules: `ReplyRecipients.kt` holds the `ReplyToParser` selection and the `LegacyReplyActionStrategy` decision. Both Android classes delegate. UT offers Reply / Reply all from the shared `MessageReaderAction` model and rules; it has no List-Post header cached, so lists reply to From.
- Attachment size: `ReaderSize.kt` holds the `SizeFormatter` thresholds. Android picks its localized string from them. UT records the body size in `MailAttachmentInfo` and shows English text.
- `MessageReaderViewModel` from `reader/impl` is hosted in `MailReaderHost`. It owns the attachment list and the Reply / Reply all effects. UT supplies `UtAttachmentViewInfoMapper` and the effect wiring. Server search still maps attachments directly, with no hosted model.
- Attachment size: UT already records the decoded body size in `MailAttachmentInfo` from the store (`attachmentInfoWithSize`), so the size shows.

## Also moved (fourth round)

- Attachment card: the layout of androidMain `AttachmentCard` is now commonMain `AttachmentCardContent`. Android `AttachmentCard` is a thin wrapper passing its localized string resources; UT's reader draws attachments with the shared card (tap or download icon saves). The card shows no MIME type, as on Android.
- Reader actions: `MessageReaderAction` gains Forward, Star, Unstar, Previous and Next, with new effects in `MessageReaderViewContract`. `availableReaderActions` (commonMain) decides what to offer: reply rules, Forward only with a complete plain-text body, Star or Unstar by flag state, paging only with a neighbour. UT shows `DefaultMessageReaderBottomSheet` from a "Message actions" button and maps the effects to its own reply, forward, flag and open-message events; paging ids come from the current list. Android's sheet set is unchanged (Reply, Reply all); its fragment handles the new effects but never receives paging ones.

## Also moved (fifth round: header and show-pictures prompt)

- `ReaderHeaderState` (commonMain) holds the header's text decisions: avatar letter (`contactLetter`, the logic of Android `ContactLetterExtractor`, which now delegates), sender name and address, collapsed recipient line, expanded groups, and the expand toggle. `ReaderMessageHeader` is the shared Compose layout (avatar, name, address, date, star, crypto chip, "To:" line, Show/Hide details); `MessageReaderPage` uses it, so UT's reader now has Thunderbird's header shape. The Android XML `MessageHeader` is unchanged and already used the moved recipient logic.
- `ReaderCryptoStatus` is the status model of `MessageCryptoDisplayStatus` without resource ids (tone, enabled, key flags). Android keeps the enum with its resources and OpenPGP mapping and delegates `hasAssociatedKey` and `isUnknownKey`; a test keeps the names in step. UT has no OpenPGP, so it never shows the chip.
- `ReaderRemoteContent` is the show-pictures prompt state (Undecided, Allowed, Blocked). The reader page shows "Show pictures / Keep blocked" when the message has remote pictures. UT passes the answer to the Qt helper through `MessageHtmlDocument.remoteImages`: Allowed starts it with `--remote-images`, Blocked drops `--has-remote-images` so the helper offers nothing, Undecided keeps the helper's own button. HTML rendering and blocking are unchanged. Android keeps its own remote-content bar.

## Also moved (sixth round: display settings and refile actions)

- Fixed-width font: the Thunderbird setting `isUseMessageViewFixedWidthFont` (key `messageViewFixedWidthFont` in the UT file) is now stored and shown on the shared settings screen. Plain-text bodies that UT renders in the Qt viewer go through `HtmlProcessorFactory` with `HtmlSettings.useFixedWidthFont`, so the `<pre>` gets Thunderbird's `font-family: monospace` rule; `MessageBodyHtml` reads the setting at each render. The cached-text reader page draws the plain body in a monospace font when it is set.
- Auto-fit width stays hidden. Android implements it as `WebSettings.loadWithOverviewMode`; the Qt web viewer runs with JavaScript off and has no overview or zoom setting, so there is nothing to honour it with.
- Reader menu: `ReaderMessageMenu.kt` (commonMain) holds Thunderbird's `message_view_option_menu` split: delete, mark read/unread, archive and move in that order, with only delete in the bar by default and archive and move behind "More" (Thunderbird's refile submenu). It also holds the `MessageViewFragment.onDelete` rule for asking first (confirm delete, or confirm delete starred on a starred message). `MessageReaderPage` draws the bar and overflow and reports Delete, Archive and Move page actions. Star stays in "Message actions", copy and spam are not offered.
- UT adapters: `LiveMailEvent.RefileOpen` files the open message through the same `repository.refile` and `BulkRefile` move journal as the list's selection bar (no new sync path), then returns to the folder. Move uses the shared `ChooseFolderScreen` through `MoveTargetPicker`; delete asks with the list's `MessageListDeleteConfirmationDialog`. Targets follow the list's rules (not the open folder, not a folder never synced).
- Which refile actions sit in the bar is Thunderbird's `isMessageViewDeleteActionVisible` family. The shared settings screen has no row for it yet, so UT uses Thunderbird's defaults and the row stays hidden.

## Not done

- Identity matching in UT is by account address only; UT has no contact names.
- `MessageViewFragment` and the XML header are untouched.

## Remaining steps, in order

0. A shared settings row for the reader's visible refile actions, then pass the stored choice to `readerMenu`.
1. Multi-identity names and contact lookup behind an interface.

