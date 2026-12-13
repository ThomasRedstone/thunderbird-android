# Ubuntu Touch message reader port plan

Spike result for bringing Thunderbird's message reader to the Ubuntu Touch (UT) app. The rule is the same as for the
drawer and setup wizard: start from Thunderbird's code, move it to Kotlin Multiplatform (KMP), keep UT-only code to
adapters.

## Android reader map

All under `legacy/ui/legacy` (`com.fsck.k9.ui.messageview`, `com.fsck.k9.view`).

| Piece | Today | Portable? |
| --- | --- | --- |
| `MessageViewFragment` (1300 lines), `MessageViewContainerFragment` | Android fragments: menus, intents, permissions, cursor/pager | No. UT has its own screen host and actions. |
| `MessageTopView`, `MessageContainerView` | XML + Android `WebView` | No. UT keeps the Qt HTML viewer process for bodies. |
| `MessageHeader.java`, `message_view_header.xml` | XML views | Layout no; its text decisions yes (see below). |
| `RecipientNamesView`, `RecipientLayoutCreator` | custom Views | Layout no; name selection yes. |
| `MessageViewRecipientFormatter` | Android: contact lookup, `Spannable` colour | Name rules moved (below); contact lookup stays Android. |
| `DisplayRecipientsExtractor` | Android types (`Message`, `LegacyAccount`) | Selection rule moved (below). |
| `AttachmentView.java`, `message_view_attachment.xml` | XML | No. |
| `AttachmentListModalBottomSheet` | Compose, Android | Candidate once it drops Android types. |
| `feature/mail/message/reader/api` | KMP Compose: `MessageReaderPage`, `AttachmentUiItem`, `AttachmentCard` (androidMain) | Already shared; UT uses `MessageReaderPage`. |
| `feature/mail/message/reader/impl` | KMP: view model, bottom sheet, CSS providers | Partly shared; not yet used by UT. |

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

## Not done

- UT attachment sizes show nothing: `MailAttachmentInfo` has no size yet (`UNKNOWN_ATTACHMENT_SIZE`).
- Identity matching in UT is by account address only; UT has no contact names.
- `MessageViewFragment` and the XML header are untouched.

## Remaining steps, in order

1. Carry attachment size from the cached part into `MailAttachmentInfo`; add a commonMain size formatter for UT.
2. Split a commonMain composable out of androidMain `AttachmentCard` and use it for UT attachments.
3. Header actions: use the Bolt reader toolbar that `MessageReaderBottomSheet` / `MessageReaderAction` describe.
4. Adopt `MessageReaderViewModel` from `reader/impl` in the UT host.
5. Crypto/status chips and the "show images" prompt: move the status model; UT's HTML viewer decides blocking.
6. Multi-identity names and contact lookup behind an interface.

Body rendering stays in the Qt viewer throughout.
