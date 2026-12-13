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

## Not done in this slice

- The extractor on Android still has its own selection loop; it should call the shared function once the Android
  formatter can return a plain string (contact colour spans make it a `CharSequence` today).
- Identity matching in UT is by the account address only; Thunderbird's multi-identity descriptions need identities in
  the UT account model.
- Contact names (`ContactNameProvider`): UT has no contact source.
- `MessageViewFragment` was not touched.

## Remaining steps, in order

1. Date and time in the header: move the message-view date formatting (`DateFormatter` use in `MessageHeader`) to a
   commonMain formatter taking a locale; show the date under the sender.
2. Expandable header: tap the recipient line to show full To/Cc/Bcc (Android `RecipientNamesView` behaviour) as a
   `MessageReaderPage` state; move the expanded-list model to `reader/api`.
3. Attachment model: make `AttachmentUiItem` (already commonMain) the UT attachment type, replacing
   `MessageReaderAttachment`, with Thunderbird's size formatting and icon choice (`AttachmentCard` is androidMain;
   split a commonMain composable out of it).
4. Header actions: replace the button rows in `MessageReaderPage` with the Bolt reader toolbar that
   `MessageReaderBottomSheet` / `MessageReaderAction` already describe.
5. Adopt `MessageReaderViewModel` from `reader/impl` in the UT host, so state and actions come from Thunderbird.
6. Crypto/status chips and the "show images" prompt: move the status model; UT's HTML viewer decides blocking.
7. Make the Android extractor and `MessageHeader` use the shared recipient functions (step above), then retire the
   duplicated Android code. Needs the Android side tested on a device or emulator.

Body rendering stays in the Qt viewer throughout; none of these steps change it.
