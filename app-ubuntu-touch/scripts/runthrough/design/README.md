# Design comparison with Thunderbird for Android

Two tools that keep the Ubuntu Touch app looking like Thunderbird for Android.

## design-structure: a run-through step

`structure.sh` adds the `design-structure` step to the run-through, after open-inbox, and a check of the Move panel inside
move-archive (that step already opens it with a message it then moves, so the design step need not open and mark one read). It checks that the main screens
have the structure of Android's, and fails on a structural mismatch that is not listed in `known-mismatches.txt`:

| finding id | what it checks |
|---|---|
| `list-rows` | the INBOX list shows at least 2 whole message rows |
| `list-first-row-depth` | the first row starts within 160 dp of the top of the window (Android: about 64 dp, under the toolbar) |
| `list-row-height` | each row is 56-120 dp tall (Android: 72-96 dp) |
| `list-row-width` | each row spans at least 85% of the window |
| `list-row-avatar` | each row starts with a filled disc at least 24 dp wide (Android's 40 dp avatar) |
| `list-row-star` | each row has a 20-64 dp button in its right half (the star) |
| `drawer-unread-count` | the drawer's Inbox entry carries its unread count (`Inbox 3`) |
| `drawer-folders` | the drawer lists at least 4 folders |
| `drawer-folder-icons` | every drawer folder has an icon before its name |
| `drawer-folder-order` | the drawer lists Inbox, then Outbox, then the special folders (Archive, Drafts, Sent, Trash, Spam, Junk) before the rest |
| `drawer-folder-tree` | no folder is listed by its full path beside its parent (`Work.Projects` beside `Work`): children nest under it |
| `plain-button-list:PAGE` | PAGE (list, settings, account-settings; move-page in the move-archive step) is not a column of 4+ stacked wide text buttons with no icons: the shape of a stand-in page |

### Why structure and not pixels

Comparing screenshots with reference images breaks on every change we want to make: the density moving from 2.75 to 2.5,
Roboto replacing DejaVu, a colour role, a message's date. A tolerance loose enough to survive those also passes a stand-in
page. So the step asserts what should hold whatever the font and density:

- **Where things are** comes from the app's semantics dump (`SemanticsDump.kt`): the list rows, their star buttons and the
  drawer's entries, with their boxes. Sizes are converted to dp and compared against wide ranges.
- **What the dump cannot say** is read from pixels inside a box the dump gave, by shape rather than colour: a row's avatar is
  a run of one non-background colour at least 24 dp long on the row's middle line (text strokes and the unread dot are far
  narrower); an icon before a label is ink in the first 56 dp, then a blank gap of at least 8 dp (word spaces are about
  4 dp), then the text. The background is the commonest colour in the sampled strip, so the light and dark themes and a
  selected entry's highlight work alike.

Each rule was checked against the Android reference screenshots (it passes) and against today's build at both 1 px/dp
(the normal run) and the phone's density at the time, 2.75 (the capture below; the phone is now 2.5).

### Known mismatches

`known-mismatches.txt` lists finding ids that are reported (`design-structure: known mismatches still present: ...` in
`run.log`) without failing the step, each with the reason. Remove a line in the change that fixes it. When a listed
finding stops occurring, the step logs `STALE allowlist entry ID` so the line can go. An entry is only judged for a page the run
actually checked.

To see what a check saw, run with `RT_DESIGN_SHOTS=1`: each page checked is kept as `design-PAGE.png` and `.sem` in
the run directory. A page with 4+ stacked buttons that passes logs how many had a leading icon.

## design capture: screenshots at the phone's size

`capture-run.sh` runs `capture.sh` in place of the run-through scenario, against the design mailbox (RunthroughServer's
optional sixth argument `design`: an inbox of 8 messages with unread, starred, an attachment and an HTML message; folders
Work, Work.Projects, Work.Projects.Alpha and Personal). It shoots the same named screens as the Android reference
(`01-message-list`, `02-drawer`, `03-reader-plain`, `06-reader-actions`, `07-composer-new`, ... and the setup pages) into
the run directory as `NAME.png` with the semantics dump beside it as `NAME.sem`.

    design/capture-run.sh                                  # bash run.sh 0.0.0-design --target xvfb
    design/capture-run.sh path/to/wrapper.sh design-after  # through a wrapper that calls run.sh (env passes through)

What it sets:

- `RT_XVFB_SCREEN=1080x2260` and `RT_WINDOW=1080x2260` at 0,0: the Fairphone 4's 1080x2340 panel less its 80 px status bar.
- `RT_PHONE_MODE=1`: the app starts with an `APP_ID`, so it takes its Ubuntu Touch paths (`Main.kt`): the phone's UI density
  (`FP4_UI_DENSITY`) and a window the size of the screen. The capture needs no change to the app, and it follows the
  density when `Main.kt` changes.
- `RT_XD_SCALE`: xdrive's pixels per dp, read from `FP4_UI_DENSITY`, so the scenario's dp coordinates land.
- `MAIL_THEME=dark`, as on the phone; `RT_SERVER_SEED=design`; `RT_ACCOUNT_NAME="Test Account"` (Android's reference account).

The harness options are general (`run.sh` top): `RT_XVFB_SCREEN`, `RT_WINDOW`, `RT_WINDOW_X`, `RT_WINDOW_Y`, `RT_XD_SCALE`,
`RT_SERVER_SEED`, `RT_PHONE_MODE`, `RT_ACCOUNT_NAME`.

Known limits: on the PC skiko renders in software (no GL context on Xvfb), and the window is the full 1080 px, as the phone's now is (it
was 1070 px while the window was decorated). Fonts are whatever the build bundles or the PC has.

When the Fairphone 4's density (`UiDensity.FAIRPHONE_4`) changes, the capture follows it, but the phone target does not:
`lib.sh` passes `-scale 2.5` to xdrive on the phone and `structure.sh`'s `ds_scale` returns 2.5 for it. Change both with
the density.
