# Ubuntu Touch port roadmap

Status: unofficial port, updated 2026-12-29. Not an upstream commitment.

## Goal

Thunderbird as a daily mail client on Ubuntu Touch, built from Thunderbird's own code. The shared Kotlin engine, the
legacy message store and sync, and the shared Compose screens run on the JVM (Compose Desktop) and ship as an ARM64
Click. Code in `app-ubuntu-touch` is only for what Ubuntu Touch does differently: Lomiri, Maliit, SignOn, Postal,
Content Hub, url-dispatcher, confinement. When a feature needs code, start from Thunderbird's and move it to a shared
(KMP/JVM) module rather than writing a local version.

## Where it is (0.1.90, 29 Dec 2026)

- In daily use on a Fairphone 4 with one IMAP account (password, TLS).
- Sync, list, read (HTML viewer), compose, reply, forward, send, drafts, Outbox, move, archive, delete, flags,
  search, unified Inbox, folder and account settings all run through Thunderbird's engine and shared screens.
- The old local mail path and the demo path are removed. See
  [ubuntu-touch-retirement.md](ubuntu-touch-retirement.md).
- 0.1.90 fixed the 25 Dec empty Inbox. A sync stopped part way had removed local messages before the new window was
  downloaded. Large removals are now held back until the server confirms them. Each sync step is recorded in
  `sync-diagnostics.log` in the app data directory.
- Mail arrives only while the app is open. Ubuntu Touch suspends apps in the background.
- The branch is 106 upstream commits behind (merge base `d34ab0e87e`, 18 Dec).

## Order of work

Each item is finished before the next one takes priority. No new screens until items 1–3 are done.

1. **Inbox and sync reliability.** No lost or ghost messages after an interrupted, killed or slow sync. The test
   double covers emptied folders, mostly-deleted folders, large gaps and repeatedly killed syncs. Next: confirm on the
   phone with the diagnostic log, and run the killed-sync case in the run-through (item 3).
2. **Notifications while the app is closed.** The push relay (`ut-mail-push`) watches the account and sends a sealed
   push. The app decrypts it and posts a Postal notification. Registration is off until `push-relay.json` is in the
   data directory. The relay needs its secrets created by the owner and a cluster deploy.
3. **On-phone run-through.** One command drives a separate app instance against a GreenMail test account. Steps: set
   up, open, read, reply, send, move, delete, search, restart, a killed sync, and typing with the on-screen keyboard
   in every text field. It must pass before each phone build is installed. It never touches the owner's account, and
   checks the target window before every tap. It skips when the phone is in use, locked or off.
4. **Merge upstream every week.** Adopt upstream's types and modules rather than keeping local forks of them. Check
   that a copy of the phone's store opens and migrates. Run the Android app once on an emulator after each merge.
5. **Start-up time and memory.** Time to first list and peak memory over five or more starts, then fix the biggest
   costs. 0.1.90 first sync: engine up 5.2 s after launch, sync finished 21 s after launch, peak 307 MB.
6. **Desktop integration.** `mailto:` links open the composer. Tapping a notification opens the message, the
   Outbox or the server settings. The app name and app id stay as they are; changing the id would move the data.
7. **Keep the original HTML in replies and forwards.** Use Thunderbird's `HtmlQuoteCreator` and body builders.
   Replies quote text only today; reopened drafts already keep their HTML part.
8. **OAuth client IDs.** The provider registry is empty, so OAuth providers (Gmail, Outlook and others) cannot be
   added. This needs registered client IDs; the engine and the sign-in flow are in place.
9. **Small upstream pull requests.** Send fixes that belong upstream (the sync ordering fix first) as small
   standalone branches off upstream `main`, following upstream `AGENTS.md`.
10. **Then:** OpenPGP, POP3, settings import/export through Content Hub, and an unread indicator or launcher
    shortcut in place of Android widgets.

## Gates for every phone build

- Full suite on the merged branch: `spotlessApply testDebugUnitTest jvmTest test detekt :quality:konsist:test` plus
  the Android app compiles.
- Click verified (launcher, JVM, AWT, Skiko, viewer).
- Run-through passes, or is recorded as skipped with the reason.
- Before install: the phone store is backed up and the backup passes `PRAGMA integrity_check`. Do not install if the
  composer has unsaved text or the Outbox has mail.
- After install: the fleet pin is updated, and the first sync is checked in `sync-diagnostics.log`.

## Related documents

- [Feature inventory](ubuntu-touch-feature-inventory.md): what each capability uses and what is missing.
- [Handover](ubuntu-touch-handover.md), [sync port plan](ubuntu-touch-sync-port-plan.md),
  [compose port plan](ubuntu-touch-compose-port-plan.md), [reader port plan](ubuntu-touch-reader-port-plan.md),
  [settings port plan](ubuntu-touch-settings-port-plan.md), [retirement inventory](ubuntu-touch-retirement.md).
- Earlier milestone evidence: [M1](ubuntu-touch-m1-evidence.md), [M2](ubuntu-touch-m2-evidence.md).

