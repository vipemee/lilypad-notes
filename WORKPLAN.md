# LilyPad Notes — workplan

Design: `docs/DESIGN.md` (approved by the owner). Device items are ticked only after the owner confirms them (`checklist.md`).
Each phase ends with a published beta and owner tests in `checklist.md`.

## 0. Setup
- [x] Repo, `:core` + `:app`, CI, release signing key, AGENTS.md (same working process as the sibling apps) (0.1.0-beta1)

## 1. Read (beta1) — the app writes nothing to the server
- [x] pond-kit: second own folder, server date in listings (pond-kit v0.3.1, unit tested)
- [x] Rerun HopMap unit tests against pond-kit (design section 9; on 2026-12-27 with pond-kit v0.4.0: HopMap 760 passed; FrogTick 124 of 125, the failing test also fails with FrogTick's own pond-kit)
- [ ] Sign in, one-way sync of the notes folder (built in 0.1.0-beta1; owner tests lp3, lp8, lp9)
- [ ] Folders and cards, compact view, pins (local), sorting (built in 0.1.0-beta1; owner test lp6)
- [ ] Read view: tables, code, checkboxes (display), math, Mermaid, links, outline, folding, images (built in 0.1.0-beta1; owner tests lp4, lp7)
- [ ] Search: ranked, extracts, typo tolerance, match jumping (built in 0.1.0-beta1; owner test lp5)

Left for later:
- [ ] Sync in the background (beta1 syncs on opening and on pull)
- [ ] Footnotes and Obsidian callouts in the read view (shown as plain text / quotes)

## 2. Write and groups (beta2) — on `Notes-test` first
- [x] pond-kit: move (conditional put is there since 0.2.2), new tag (pond-kit v0.4.0, unit tested)
- [ ] Writing allowed in `Notes-test` only; any other notes folder stays read-only until "allow writing in this folder" is turned on and confirmed (off by default, off again when the folder changes) (built in 0.1.0-beta2; owner test lp19)
- [ ] Editor (highlighting, toolbar, undo/redo, autosave), checkbox ticking in the read view (built in 0.1.0-beta2; owner test lp13)
- [ ] New note and folder, rename, move, delete, insert image (gallery or camera) (built in 0.1.0-beta2; owner tests lp14, lp15)
- [ ] Two-way sync, merge of changes on different lines, conflict copies, previous versions, trash, mass-delete stop (one test for each rule of design section 6) (built in 0.1.0-beta2; owner tests lp16, lp17, lp18, lp21)
- [ ] Conflicts screen (also the sync client's "conflicted copy" files), Trash screen, status of each note (built in 0.1.0-beta2; owner tests lp14, lp17)
- [ ] Pins in `LilyPad/state.json` (built in 0.1.0-beta2; owner test lp12)
- [ ] Groups screen from pond-kit: sign-in reuse, create, invite, accept, verify members, exclude, leave, delete (no folder sharing yet) (built in 0.1.0-beta2; owner test lp20)

## 3. Share (beta3)
- [ ] Share a folder with a group (`Notes/<name>` for each member), encrypted objects and image blobs (built in 0.1.0-beta3; owner tests lp22, lp24, lp27)
- [ ] Referenced pictures outside a shared subfolder listed before sharing (built in 0.1.0-beta3; owner test lp25)
- [ ] Merge and deletions between members (deletions go to each member's trash), key rotation (built in 0.1.0-beta3; owner tests lp23, lp26)

## 4. Owner decisions after beta3 (beta4) — design section 11
- [ ] Location data is removed from a photo when it is inserted (camera and gallery); the orientation is kept; the gallery original is not touched (built in 0.1.0-beta4; owner tests lp28, lp29)
- [ ] "Stop sharing" for the group creator: the group stays, members keep their copies (built in 0.1.0-beta4; owner tests lp30, lp31)
- [ ] The mass-delete stop asks only from 3 files up (and more than 20%) (built in 0.1.0-beta4; owner test lp18)
- [x] pond-kit v0.4.0 merged into pond-kit main (fast-forward, 82 tests passed)

## 5. First real test: a member's shared folder stops half way (beta5)
- [ ] The notes folder is made on the server when it is not there, before the folders inside it (built in 0.1.0-beta5; owner tests lp33, lp34)
- [ ] A failed upload does not stop receiving a shared folder (built in 0.1.0-beta5; owner tests lp33, lp34)
- [ ] Rounds keep what they did and go on; one file that fails does not stop the others (built in 0.1.0-beta5; owner tests lp33, lp34)
- [ ] Waits and tries again when the server asks (429, 503) or a read times out (built in 0.1.0-beta5; owner tests lp33, lp34)
- [ ] Fewer requests for a shared folder; progress shown; failures written in the journal (status or kind, no names) (built in 0.1.0-beta5; owner tests lp33, lp34)

## 6. Send a recipe's ingredients to a list app (beta6)
- [ ] Lines under an "Ingredients" / "Ingrédients" heading (sub-headings included) or the selected lines, all ticked, the unticked ones left out, shared as plain text (no server, no servings scaling)

## 7. Recipe template (beta7)
- [ ] "+" offers a blank note or a "Recipe" note: title heading, "## Ingredients" with an empty list item, "## Recipe" (French: "## Ingrédients", "## Recette"); built in, no template editor
- [ ] Sending the ingredients never sends an empty line or an empty list item

## 8. Notes folder `Notes` by default (beta8) - design section 12
- [ ] Default folder `Notes`, writable unless made read-only; other folders keep the confirmed permission; a missing folder is made on first write only
- [ ] Update from the former default: chosen folders kept; the others move once nothing is left to send
- [ ] Changing folder removes nothing, keeps unsent changes and previous versions, and carries shared folders over

## 9. Locked folders and desktop bridge (a later beta)
- [ ] Encrypted format for files and names, key storage on the phone, optional recovery key
- [ ] Lock / unlock a folder, warning about old readable copies
- [ ] Bridge: QR pairing, plain local copy, two-way, conflicts, unpair

## 10. Account and group signs on the main screen (beta9, owner request)
- [ ] Two signs (account, then group) in a pill 4 dp under the title bar, main screen only, same style as HopMap and FrogTick, no location sign; a tap says the state in words (owner test lp46)

## 11. Faster sync, Settings layout, shared signs (owner requests, 2026-12-28)
- [x] P1 Diagnose the second copy of a shared folder ("name (2)") after the move to "Notes"; options for the owner; copy behaviour unchanged until decided (diagnosed on branch sync-and-settings; decision: checklist lp47)
- [ ] P1 Fewer and concurrent requests when syncing, data-safety rules of design section 6 kept (released in 0.1.0-beta10; owner test lp48)
- [ ] P2 Settings laid out as in FrogTick: everyday settings, then "Show advanced settings" (released in 0.1.0-beta10; owner test lp49)
- [ ] P2 Shared folders, what is in them, and shared notes are marked in the lists and in search (en, fr) (released in 0.1.0-beta10; owner test lp50)

## 12. One "Account and groups" screen for the three apps (owner, 2026-12-28)
Released in 0.1.0-beta10, with pond-kit 0.5.0.
- [ ] Menu entry "Account and groups"; the shared screen (account with sign in/out, then groups); LilyPad's sentences for sign in and sign out (owner test lp51)
- [ ] Account section removed from Settings

## 13. Menu like the sibling apps, deleting a folder (owner, 2026-12-28)
Released in 0.1.0-beta11.
- [ ] P1 Delete a folder with all it holds, to the trash; refused while it is shared (owner test lp52)
- [ ] P1 "About" in the menu (version, licences), removed from Settings; "Guided tour" first in the menu, removed from Settings (owner test lp53)
- [ ] P2 "Conflicts" in the menu only when there are some, highlighted (owner test lp54)

## 14. Shorter menus, folders by a long press, recipes that ask (owner, 2026-12-29)
Built in 0.1.0-beta12; unit and Robolectric tests pass.
- [ ] P1 Menu: "Sync now" removed (the same as pulling the list down); "New folder" is under "+"; "Delete the folder" and, in a note, "Move to" are by a long press only (owner test lp59)
- [ ] P1 Long press on a folder: rename, move, delete. The folder moves in one go on the server; a shared folder stays shared (owner tests lp55, lp56)
- [ ] P1 Recipe: asks for the ingredients (names and quantities proposed from the other recipes), then for the recipe (owner test lp57)
- [ ] P1 Ingredients sent to a list with the quantity apart from the name (`name × quantity`, which FrogTick reads) (owner test lp58)
- [ ] P2 Texts of the three apps: the members of a group only reach the folder shared with the group (checked in pond-kit: one share per account, on the group's folder only; never a public link, never the app password)
- [ ] P2 Guided tour brought up to date (owner test lp60)

## 15. Locked folders and desktop bridge (owner, 2026-12-29; design section 6c, replaces section 9)
Built in 0.1.0-beta13; tests pass on the phone's side and the bridge's.
- [x] Encrypted format for names and contents, written down in `docs/LOCKED.md`, the same test vectors for the phone and the bridge
- [ ] Phone: lock and unlock a folder, keys in the Android Keystore, optional recovery key, warning about old readable copies (owner tests lp61 to lp64, lp69)
- [ ] Phone: pair a computer by QR code, unpair (owner tests lp86 to lp88)
- [ ] Bridge (`bridge/`): plain local copy, both ways, merge, conflicts, trash, stop before many deletions (replaced by the program of its own, section 24)
- [ ] Later: a paired computer gives the keys back to a new phone (until then: the recovery key); signed installer (the QR code read inside the app: section 24)

## 16. Leaving a group, what a group shares (owner, 2026-12-30)
Built in 0.1.0-beta14 with pond-kit 0.6.0.
- [ ] A member who leaves tells the others; the creator's phone takes the access away (owner tests lp70 to lp72)
- [ ] "Shared with this group" on the groups screen (owner test lp73)

## 17. False conflicts (owner, 2026-12-30)
Seen in 0.1.0-beta14: one member edits a note, two conflict copies. Released in 0.1.0-beta15.
- [x] P1 A sending whose answer was lost is recognised as the phone's own (`Journal.trying`, `recall`)
- [x] P1 In a conflict the note keeps the phone's text and the copy takes the server's, so that typing on makes no second copy
- [x] P1 "Conflicts": keep the version of the copy, or the other one (`Library.keepCopy`)
- [ ] P1 Confirmed on phones (owner tests lp78, lp81)

## 18. Joining a group without waiting, background sync (owner, 2026-12-30)
Released in 0.1.0-beta15, with pond-kit 0.6.1.
The owner chose to keep the way keys are passed on (by the creator's phone, never through the server) and to make it faster.
- [ ] P1 Periodic background sync, as in FrogTick (owner test lp79)
- [ ] P1 No more "its creator has to approve you"; both phones look for each other while someone is expected, also with the app closed; the shared folder is sent at once (owner test lp80)
- [x] P1 Tag pond-kit v0.6.1 before the release

## 19. Group folders out of the top of the files (owner, 2026-12-30)
Released in 0.1.0-beta16, with pond-kit 0.7.0.
- [x] A member's group folder is moved into the app's folder, groups already joined included; found again when it was moved
- [x] Leaving a group gives the share back; the files of the group are never deleted by it
- [x] Tag pond-kit v0.7.0 before the release
- [ ] Confirmed on phones (owner test lp83)

## 20. Colour of each group (owner, 2026-12-30)
Released in 0.1.0-beta16, with pond-kit 0.7.0.
- [x] Each group has its own colour on the phone, given automatically and changed under "Account and groups"
- [x] The group icon on folders, notes and search results has the colour of the group that reaches them; read aloud, it names the group
- [ ] Confirmed on phones (owner test lp77)

## 21. Copy the recovery key (owner, 2026-12-30)
Released in 0.1.0-beta16.
- [ ] "Copy" button where the recovery key is shown; marked as sensitive for the clipboard (owner test lp76)

## 22. Recipes are recognised (owner, 2026-12-30)
Released in 0.1.0-beta16.
- [ ] P1 A note with an "Ingredients" heading is a recipe; "Send ingredients" is in the menu of recipes only, reading and editing (owner test lp82)

## 23. Bridge: a file just written is left for the next run (found at the release of beta16, 2026-12-30)
File times are finer than the clock, so a new file could look newer than now and skip the wait. It also made the Windows build of the bridge fail for 0.1.0-beta16, whose release has no `.exe`; the bridge of beta15 is the same.
- [x] The wait counts either way (`FolderSync.read`), with a test that forces the case
- [x] The Windows bridge is in the next release: 0.1.0-beta17

## 24. LilyPad Bridge on its own: scanner in the app, where to find it (owner, 2026-12-30)
For 0.1.0-beta18, branch `bridge-guide`. The program moves to [lilypad-bridge](https://github.com/vipemee/lilypad-bridge): it signs in to Murena by itself, syncs all the notes and no longer needs the Murena client.
- [x] P1 Owner decision, 2026-12-31: as in HopMap, "Associated device" in the main menu (before Settings) and nowhere in Settings, with HopMap's screen: state, help, "Pair LilyPad Bridge…", "Get LilyPad Bridge", the code compared with "Matches" / "Doesn't match". Here several computers can be paired, each with "Unpair…". It replaces the "Computers" screen of the settings, first made on this branch
- [x] P1 The QR code is read by a scanner in the app (zxing-android-embedded 4.3.0, as HopMap); the link from a camera app still opens; same six digits, same format
- [x] P1 Camera asked for at that tap only. "Take a photo" asks for it too: Android refuses to open the camera app for an app that declares the camera and was not given it
- [x] P1 Pairing without any encrypted folder; the computer gets its message at once, not after the sync, and again when a folder is encrypted
- [x] P2 Tour, first encrypted folder, README, licences
- [x] P2 `bridge/` and its release job removed; the test vectors move to `core/src/test/resources/bridge/`; `docs/LOCKED.md` stays the reference
- [ ] Confirmed on phones (owner tests lp85 to lp89)
- [x] 0.1.0-beta18 released (2026-12-31), then LilyPad Bridge 0.2.0-beta1 on its own page

## 25. Recipe for another number of people, sending a note, background (owner, 2026-12-31)
Released in 0.1.0-beta19.
- [x] P1 "Adapt the quantities" in the menu of a recipe: the ingredients times the number wanted / the number of the recipe, shown only, never saved (`Servings`)
- [x] P1 "Send the note", as a PDF or as Markdown
- [x] P1 Two background colours under a short note in dark mode: the dark colour was on the body of the page only, and was not the green of the app
- [ ] Confirmed on phones (owner tests lp90 to lp93). The PDF was only checked in a desktop browser, not made by Android
- [ ] Later: the same in the desktop app (lilypad-bridge)

## 26. LilyPad Bridge becomes LilyPad Notes Desktop (owner, 2026-12-31)
For 0.1.0-beta20, with 0.3.0-beta2 of the program. Entries above keep the name of their time. "lilypad bridge" stays in the pairing format (`docs/LOCKED.md`), as do the folder `LilyPad/bridges` and the names in the code.
- [x] P1 The name in the screens, the tour, the README and the design; the addresses of the renamed repository
- [ ] Released, and confirmed on a phone (owner test lp94)

## 27. A new recipe asks for how many people it is (owner, 2026-12-31)
For 0.1.0-beta20, with the same in 0.3.0-beta2 of the program for the computer (its LB-27).
- [x] P1 Asked first, before the ingredients; written "For 4 people" / "Pour 4 personnes" above the "Ingredients" heading, where `Servings` reads it and no list app takes it for an ingredient; may stay empty
- [ ] Released, and confirmed on a phone (owner test lp95)

## 28. A new recipe looks like the reformatted ones (owner, 2027-01-01)
For 0.1.0-beta21, with the same in 0.3.0-beta3 of LilyPad Notes Desktop (its LB-29).
- [x] P1 Signs in the title, the headings and the line of the people, which goes under "Ingredients"; steps numbered
- [ ] Released, and confirmed on a phone (owner test lp96)
