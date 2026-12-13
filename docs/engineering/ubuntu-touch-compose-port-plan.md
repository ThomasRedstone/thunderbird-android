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

| Piece | Location (legacy/) | Kind | Move? |
|---|---|---|---|
| Reply/forward subject rules | `ui/legacy/.../activity/MessageCompose.java` (`processMessageToReplyTo`, `processMessageToForward`) | Pure logic, inline in an Activity | Done: `ResponseSubject` |
| Subject stripping (`Re:`, `Fwd:`, list tags) | `core/.../helper/Utility.java` `stripSubject` | Pure logic, Java | Yes, next candidate |
| Quote prefix, quote header, reply style | `ui/legacy/.../ui/compose/QuotedMessagePresenter.java`, `core/.../message/quote/*` | Mixed: quoting is pure, presenter is View-bound | Quote helpers yes, presenter no |
| Recipient parsing and validation | `core/.../EmailAddressValidator.kt`, `Address` (mail:common), `RecipientPresenter.kt` | Validator pure; presenter needs Android and `LegacyAccount` | Validator and reply-target selection yes |
| Reply-to / reply-all recipient selection | `ReplyToParser` (core) via `RecipientPresenter.initFromReplyToMessage` | Pure logic over `Message` | Yes, once `Message` is available in commonMain |
| Identity selection | `MessageCompose.setIdentityFromMessage`, `IdentityHeaderParser.java`, `core.android.account.Identity` | Pure logic over `Identity` | Yes |
| MIME building | `core/.../message/MessageBuilder.java` (`SimpleMessageBuilder`, `PgpMessageBuilder`) | Pure except attachments, PGP, Android `Context`/URIs | Plain-text path yes; PGP and attachments later |
| Signature insertion, `MessageCompose` UI, `RecipientView`/`RecipientSelectView`, `MessageContentView`, attachment views, `OpenPgpApiManager` | `ui/legacy` | Android UI | No: replaced by Compose UI |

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

## Remaining steps, in order

1. Move the quote helpers (`TextQuoteCreator`, `HtmlQuoteCreator`); they need `Message`, `Address` and
   `CoreResourceProvider` in commonMain first, so they follow step 3.
2. Move recipient parsing/dedup (validator is done) and replace the UT recipient handling in
   `ComposerViewModel`. Note the validator regex uses JVM-only `&&` class intersection; fine for the
   jvm/android targets, rewrite before adding any other target.
3. Move reply-to / reply-all target selection (`ReplyToParser`) once the `Message`/`Address` types
   are reachable from commonMain; delete `replyTargets` and own-address filtering from
   `ResponseDraftFactory`.
4. Move the threading header logic (`In-Reply-To`, `References`) out of `MessageCompose` and
   `ResponseDraftFactory` into one shared function.
5. Move identity selection (`IdentityHeaderParser`, match-to-recipient) and give UT multiple
   identities.
6. Split `MessageBuilder` into a pure plain-text builder in commonMain and the Android-only
   attachment/PGP parts; have `OutgoingMailSender` use it.
7. Replace `ComposerScreen` pieces with shared Compose components: recipient chips, then quoted-text
   toggle and identity picker, following the nav drawer and setup wizard conversions.
8. HTML compose, attachments and PGP, after the above.
