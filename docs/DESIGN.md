# LilyPad Notes — design (draft for approval, 2026-12-27)

Markdown notes on Android, from the Murena Notes folder. Third "Pond" app after HopMap and FrogTick.
AGPLv3, English and French, no Google services.

## 1. Decisions already taken (owner, 2026-12-27)

New app (FrogTick shell + pond-kit), not a fork. Reads the `.md` files directly. Groups share a folder with its
images, everyone edits, end-to-end encrypted. Full Markdown. Rendered read view + source editor. Folders + rich
cards, compact view, pinned notes. Ranked offline search with typo tolerance and match jumping. Sort by
modified, title, creation, recently opened, remembered per folder. Not in v1: tags, search filters, manual order.

## 2. Application

- `io.github.vipemee.lilypad`, Kotlin, minSdk 26, arm64, built and released like FrogTick.
- `:core` (plain JVM, unit tested): paths, links, index, search, sorting, sync, merge. `:app`: screens.
- From pond-kit: account, sign-in, groups, safety numbers. From FrogTick: frame, menu, settings, tour, journal,
  trash screen.

## 3. Screens

1. **Notes**: breadcrumb, folders first, then cards (title, formatted excerpt, first image, date). Pinned on
   top. Compact switch, sort menu, search, new note, pull to sync. Status icon per note: not sent, conflict.
2. **Read**: rendered page, checkboxes tick in place, outline panel from headings, foldable sections, find in
   note. Relative `.md` links and `[[wiki]]` links open the note; back returns.
3. **Edit**: source text with highlighting, toolbar (heading, bold, list, checkbox, table, code, link, image),
   undo/redo, autosave.
4. **Search**: results with highlighted extracts; a tap opens at the first match, arrows go to the next.
5. **Groups** (pond-kit), with a "Shared folder" row per group. **Settings**, **Trash**, **Conflicts**.
6. **Associated device**, in the menu before Settings, as in HopMap: LilyPad Notes Desktop, the scanner of its QR code, the paired
   computers.

## 4. Markdown rendering — one point to approve

Read view: a local WebView with bundled libraries (markdown-it, KaTeX, Mermaid, highlight.js). Native Android
rendering (Markwon, used by Nextcloud Notes) has no Mermaid and makes folding and wide tables hard. Nextcloud's
editor highlighting and toolbar are still reused for the edit screen.

Notes from group members are untrusted: raw HTML off, strict content policy, scripts only from the app, Mermaid
in strict mode, no network from the page. Web images load only on a tap.

## 5. Images and attachments

- Links resolve from the note's folder, including `../`, `%20` and spaces. Never outside the notes root.
- Kept on the phone for offline reading; setting: all, on Wi-Fi only, or when opened.
- Insert from gallery or camera: copied to the nearest existing `resources` folder (else one next to the note),
  relative link written.
- A broken link shows a placeholder with its path.

## 6. Files and safety of the real notes

- Local copy of the notes folder in the app's private storage; the screens only read that copy.
- Sync (WebDAV): compare server version tags; upload only if the server version is the one we started from
  (`If-Match`), new files only if absent (`If-None-Match`).
- Changed on both sides: text is merged when the changed lines do not overlap; otherwise both are kept
  (`name (conflict date).md`) and listed in Conflicts. The note keeps the text of the phone that sends last,
  the copy holds the one that was on the server.
- What the phone sends is remembered until the server answers: found there later, it is the phone's own text and
  never a conflict.
- Before a file is replaced, the previous version is kept (last 10 per note, 30 days).
- Delete = move to `LilyPad/trash/` on the server, never a direct delete.
- A sync that would remove 3 files or more, and more than 20% of the notes, stops and asks.
- The app never rewrites a note the user did not edit. Line endings and front matter are kept as found.
- The notes folder is `Notes`, the Murena default, and writing there is allowed by default (it can be made
  read-only). Any other folder is read-only until "allow writing in this folder" is turned on and confirmed.
- A missing notes folder is made when something is first written to it (new note, new folder, received shared
  folder), never by reading.
- Changing the folder changes nothing on the server: nothing is deleted, moved or sent. It is refused while
  changes are not sent. Previous versions stay on the phone with their folder.
- A shared folder follows the notes folder: it is copied into the new one and the sharing goes on with what it
  remembers, so that nothing looks deleted or new to the others. The former folder is only read. A folder of the
  same name is used only when everything in it is identical to the shared one; else the copy takes a free name
  ("name (2)"), so that other notes never reach the group.

Speed: a folder whose version tag did not change is not listed again, also at a pull; every folder is listed
again after a time (setting, 24 hours), as is every file of a shared folder. Folders are listed and files read
several at once (setting); what is written, on the phone or on the server, is written one step at a time.

Pins are kept in `LilyPad/state.json`, not in the notes. "Recently opened" stays on the phone. Creation date:
front matter `created`, else the server date the first time the app sees the file (approximate for old notes).

## 6b. Editing on a computer (owner requirement, 2026-12-27)

No editor of our own on the computer. Notes are edited with an existing Markdown editor, on a folder kept in step by
LilyPad Notes Desktop (section 6c), or by the Nextcloud/Murena desktop client when no folder is encrypted; not by both on
the same folder. The app therefore keeps the files portable:

- Plain UTF-8 `.md`, relative standard links for images and notes; `[[wiki]]` links are read, never required.
- No app data inside the notes folder; nothing essential lives only on the phone (pins: see section 6).
- Hidden files and folders (such as `.obsidian`) are ignored.
- Changes made elsewhere (edit, rename, move, delete) are picked up at the next sync. Sync-client
  "conflicted copy" files are listed in Conflicts.
- Math, Mermaid and checkboxes use the common syntax, so the same note renders on both sides.
- Shared folders: an edit made on a computer reaches the group when that member's phone next syncs.

Suggested editor: Obsidian (free, closed source) with "Use [[Wikilinks]]" off, new links as relative paths,
attachments in a `resources` subfolder of the current folder. Open-source alternative: VSCodium.

## 6c. Locked folders and the desktop bridge (owner decision, 2026-12-27)

Encryption is optional, per folder. A locked folder stays under `Notes/<name>`, but its files and file names are
encrypted on the phone before upload; Murena and other note apps cannot read them. Unlocked folders are as above.

**LilyPad Notes Desktop** (LilyPad Bridge until 2026-12-31) is a program for the computer, with its own repository, guide and releases since beta18
([lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop); owner decision, 2026-12-30). The first one, in this
repository from beta13 to beta17, copied encrypted folders only and needed the Murena desktop client.

- Signs in to Murena by itself (an app password of its own) and keeps all the notes, not only the encrypted ones,
  in a plain local folder that Obsidian or another editor opens. Both ways, with the phone's rules for conflicts,
  the trash and many deletions.
- Paired with the phone by QR code, on the model of hopmap-viewer pairing, for the encrypted folders only: it
  receives their keys. Without it these folders are listed, not copied.
- Encrypts edits back; an encrypted folder is never written in plain text on the server.
- The plain copy is readable on the computer's disk: use disk encryption.
- Unpaired from the phone, it loses the encrypted folders; its access to the account ends when the user signs out
  there or removes its app password on the Murena website.

Recovery: an optional recovery key, shown once when the first folder is locked, to print or save; it can be skipped
after a clear warning. A paired computer can also give the keys back to a new phone. Without either, the locked
notes are lost.

Locking an existing folder does not erase the readable copies in Murena's versions and trash: the app says so and
tells the user to empty them. Shared locked folders stay locked for every member.

Until phase 4, do not put new sensitive data in the notes on the assumption that it is protected.

## 7. Search and sorting

SQLite full-text index on title, headings and body, accents ignored. Ranking: title, then heading, then body;
exact before prefix before typo. Typos: close words from the index vocabulary (one or two letters of
difference) when exact results are few.

## 8. Group folders

The shared folder is an ordinary folder `Notes/<name>` for each member, so other note apps still see it. The
exchange goes through the encrypted group folder, on FrogTick's model: each phone writes only its own objects
(`objects/<fileId>/<memberId>.bin`), so uploads never collide; images are encrypted blobs named by their hash.
Text is merged as in section 6; a deletion moves the file to each member's trash.

- A top-level folder is safe to share. For a subfolder, referenced images outside it are listed before sharing;
  the user chooses to share them too or not.
- As in FrogTick, only the exchange is end-to-end encrypted. The plain copies in each member's `Notes` are
  readable by Murena. App texts must say so.
- A membership change makes each phone rewrite its objects; for large image folders this costs data.

## 9. Changes needed in pond-kit

1. Allow a second own folder (the notes folder) beside `LilyPad/`. The app password opens the whole account;
   this confinement is the app's own limit, so it stays exact and tested.
2. `Cloud`: conditional `put`, `move`, and server date in listings.
3. New tag, FrogTick and HopMap tests rerun. Their behaviour does not change.

## 10. To check during development

- Which folder Murena Notes uses on this account, and that subfolders show as categories there.
- Server behaviour for `If-Match` and `If-None-Match` on Murena.
- Whether pins should follow Nextcloud favourites.
- pond-kit's groups have not been run against a real Murena server yet (FrogTick tests ft6, ft21 to ft28).

## 11. Decisions after beta3 (owner, 2026-12-27)

1. A photo inserted from the camera or the gallery loses its location data (and its other descriptive data). Its
   orientation stays right. The original in the gallery is not touched.
2. The group creator can stop sharing a folder. The group stays and every member keeps their copy.
3. A shared folder is received automatically.
4. Many deletions in a shared folder are confirmed twice when both limits are reached: for the shared folder, and
   for the notes folder.
5. Previous versions are kept on the phone only.
6. The mass-delete stop asks only from 3 files up, keeping the 20% rule.
7. The pond-kit changes go to pond-kit main.

## 12. Default folder `Notes` (owner, 2026-12-28, beta8)

The default notes folder was `Notes-test` up to beta7 and is now `Notes` (section 6). On update:

- A phone where a folder was chosen in the settings keeps it (`Notes-test` stays writable if it was chosen).
- A phone that only had the former default moves to `Notes`. While changes are not sent, or without a network
  to send them, it stays on `Notes-test`, writable, and moves after the sync that sends them.
- Naming `Notes-test` in the settings while it was already the default wrote nothing down, so such a phone is
  treated as never having chosen, and moves.

## 13. Folders and recipes (owner, 2026-12-29, beta12)

- Renaming or moving a folder is one move on the server. Until it is sent, the phone keeps it as a move of each
  file plus the folder's own; when the server cannot do it in one go (a folder of that name came meanwhile), the
  files go one by one, never over another file, and the old folder goes to the trash once it is empty.
- A shared folder is followed by its place, kept with the group and in `LilyPad/shares.json` for the account's
  other phone. A shared folder with pictures kept next to it can be renamed, not moved. One shared folder never
  goes into another.
- As for a single note, links of other notes to a moved folder are not written again: the app never rewrites a
  note the user did not edit.
- An ingredient is written `- name : quantity`; the last " : " separates them, and a " : " typed in a name
  becomes " - ". Lines written by hand ("200 g de farine") are read too.
- To a list app, an ingredient is sent as `- name × quantity`, the form FrogTick writes and reads itself.
- A new recipe asks first for how many people it is (owner, 2026-12-31). It is written "👥 **For 4 people**" under
  the "Ingredients" heading, where the owner's own recipes have it; `Ingredients` skips that line. It may stay empty.
- A new recipe looks like the owner's own (owner, 2027-01-01): a sign in the title, the two headings and the line of
  the people, never in an ingredient, and the steps numbered, one a line. A text with its own Markdown is left alone.
- For another number of people (owner, 2026-12-31), a recipe is only shown: `Servings.adapt` changes the text given to
  the page, never the file, and boxes cannot be ticked then. Plain proportion on the lines `Ingredients` reads; a size
  ("2 tins of 400 g"), a percentage, a temperature or a flour type stays. A number it is not sure of stays as well.
- A PDF is printed by a second page, out of sight, on white and unfolded (`ReadActivity.sendPdf`, `PdfFile`); when
  Android refuses to write it directly, its print screen opens.

## 14. Encrypted folders and the bridge as built (beta13 and beta18; details of section 6c)

- The format and its limits: [LOCKED.md](LOCKED.md). Only folders at the top of the notes folder.
- Encryption sits between the sync and the server (`LockedNotes`): the copy on the phone, the search, the merge and
  the sharing work on plain text as before.
- One master key for the account, whose recovery key opens every folder; one derived key per folder and locking.
- A member's copy of a folder shared encrypted is encrypted once by itself; the member may decrypt it.
- Not built: a computer giving the keys back to a new phone.

On the phone, for LilyPad Notes Desktop (beta18):

- "Associated device" is in the main menu, in HopMap's place and with HopMap's screen, wording and dialogs (owner,
  2026-12-31); not in Settings. LilyPad Notes Desktop shows this path: menu, "Associated device", "Pair LilyPad Notes Desktop…".
  Unlike HopMap, several computers can be paired; each is listed with "Unpair…".
- What is scanned in the app and the link opened by a camera app are handled by the same code
  (`AssociatedDeviceActivity.pair`): same six digits, nothing given before the user has said that they match.
- The message to the computer is written at once, beside a sync that may last, also when no folder is encrypted.
  Without a network it goes with the next sync; it is written again at each change of the keys.
- The app declares the camera, so Android refuses to open the camera app until it is allowed: "Take a photo" asks
  for it too. Refused, a message gives the other way (camera app for the code, gallery for the photo).
