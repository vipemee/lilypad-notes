# LilyPad Notes - what's new

## 0.1.0-beta21 (2027-01-02, the look of a new recipe)

### Improvements
- A new recipe has the look of the reformatted ones: 🍽️ in the title, 🛒 Ingredients, 👥 **For 4 people**, 🍳 Recipe, and its steps numbered, one per line. A text with its own list or headings is left as typed. Recipes already written do not change.

## 0.1.0-beta20 (2026-12-31, LilyPad Notes Desktop)

### Improvements
- A new recipe first asks how many people it is for, and the note says it ("For 4 people"). "Adapt the quantities" then knows the number. It may stay empty.
- The program for the computer, LilyPad Bridge, is now called LilyPad Notes Desktop: "Pair LilyPad Notes Desktop…" in "Associated device". Its page is https://github.com/vipemee/lilypad-notes-desktop; the old address leads there.

### Good to know
- A computer already paired stays paired. The pairing is the same, whatever the version on either side.

## 0.1.0-beta19 (2026-12-31, quantities for more people, sending a note)

### New features
- Recipes: "Adapt the quantities", in the menu, shows the ingredients for the number of people you want. The number the recipe gives ("For 4 people") is read; otherwise the app asks. "+" and "−" change it, "✕" goes back. It is only shown: the note never changes, and its boxes cannot be ticked meanwhile. "Send ingredients" and "Send the note" send what is shown.
- "Send the note", in the menu of a note: as a PDF, with its pictures, or as a Markdown file.

### Fixes
- In dark mode, a short note had two background colours.

### Good to know
- Only the ingredients are adapted, not the quantities written in the preparation, the cooking times or the size of the tin. Results are exact, so an egg may come in halves.
- The PDF of an encrypted note is not encrypted, nor is its Markdown file.
- Tested with unit and Robolectric tests and in a desktop browser, never on a phone.

## 0.1.0-beta18 (2026-12-31, associated device, the new LilyPad Bridge)

### New features
- "Associated device" in the menu, as in HopMap: what LilyPad Bridge is for, when you do not need it, and where to get it, with the addresses to send to your computer.
- "Pair LilyPad Bridge…" there scans the QR code in the app; you then compare the code on both screens. Scanning it with the camera app still works. Each paired computer is listed and can be unpaired.

### Improvements
- LilyPad Bridge is now a program of its own, with its own page: https://github.com/vipemee/lilypad-bridge. It signs in to Murena by itself, keeps all your notes in step, not only the encrypted folders, and no longer needs the Murena client.
- A computer that was just paired gets its answer at once instead of after the sync, also when no folder is encrypted yet. The keys follow when you encrypt one.
- The guided tour and the screen shown with the first encrypted folder say how to read these folders on a computer.

### Good to know
- New permission: the camera. It is asked for when you scan a QR code, and also when you take a photo for a note: Android asks this of every app that can use the camera. If you refuse, insert the photo from the gallery.
- LilyPad Bridge is no longer attached to the releases of LilyPad Notes. The first download of the new one is not published yet: until it is on its page, keep the one of beta13 to beta17 if you use it. The pairing format is the same.
- Tested with unit and Robolectric tests, never on a phone.

## 0.1.0-beta17 (2026-12-30, LilyPad Bridge)

### Fixes
- LilyPad Bridge: a file written at that very moment could be copied before it was finished. It now always waits for the next round.
- LilyPad Bridge for Windows is back: it was missing from 0.1.0-beta16.

### Good to know
- The app on the phone is the same as in 0.1.0-beta16. If you use LilyPad Bridge, install the new one.

## 0.1.0-beta16 (2026-12-30, group colours, group folders, recipes, copying the recovery key)

### New features
- Groups: each group has its own colour, and the group icon on folders, notes and search results now has the colour of the group it is shared with. "Account and groups" shows the colour of each group; tap it to choose another of the eight. The colour is yours: it is kept on this phone, so another member may see another one.

### Improvements
- "Send ingredients" is in the menu of recipes only, when reading and when editing. A recipe is a note with an "Ingredients" (or "Ingrédients") heading: those made with "+", "Recipe" have it, and adding the heading to any note makes it one.
- Recovery key: a "Copy" button under the key, for instance to paste it into a password manager. The key stays on screen, and Android 13 and later hide it in the preview of the clipboard.
- Groups: on the Murena account of someone who was invited, the folder of the group is now in `LilyPad/`, no longer at the top of their files under a name like `1c90173f…`. Folders already there are moved at the next sync. If it is moved by hand, the app finds it again.
- Leaving a group takes its folder out of your files at once.

### Good to know
- Two phones on the same Murena account: update both. One left on an earlier version no longer finds the folder and forgets the group.
- Tested with unit and Robolectric tests and a server in memory only, never on a phone nor on a real Murena account.

## 0.1.0-beta15 (2026-12-30, false conflicts, background sync, joining a group)

### New features
- "Conflicts": after comparing, choose the version to keep, the copy's or the other one. The note takes it and the copy goes to the trash; the text replaced stays in the note's previous versions.
- Your notes and groups sync in the background, every 30 minutes, without opening the app, as in FrogTick. The interval is in the advanced settings (15 minutes or more).

### Fixes
- A note changed by one person on one phone could end up in "Conflicts": when the answer of the server was lost (screen off, app left, network gone) and the typing went on, the phone took its own text for someone else's. It now knows what it sent.
- After a conflict, typing on in the open note made a second copy. The note now keeps the text of the phone it is typed on, and the copy holds the other version.
- After you accept an invitation, the app no longer says that the group's creator has to approve you: nobody has anything to approve. It says "Joining the group…".
- The shared content comes sooner. While someone is invited, the creator's phone looks for their answer by itself: every 10 seconds with the app open, every minute or so with it closed, less often as time goes by (Android may delay this on a phone at rest). It then sends the content at once, and the new member's phone looks for it the same way.
- The creator's phone still has to be on and connected. Until now LilyPad Notes even had to be opened there. Both phones need this version.

### Good to know
- Copies made before stay: open "Conflicts", compare, and choose the version to keep.
- Every phone of the group needs this version.
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta14 (2026-12-30, invitations, who left a group, what a group shares)

### New features
- "Share the journal", in Settings: sends the journal to an app of your choice, when something goes wrong. It now also says what happens to invitations.

### Improvements
- "Account and groups": someone invited appears in the group at once, with what became of it: being sent, waiting for their answer, or why the server refused. "Cancel" takes the invitation back.
- "Account and groups": under each group, "Shared with this group" names the folder it shares. Its notes and subfolders are all shared, so they are not listed.

### Fixes
- An invitation waited, without a word, until the notes of a shared folder were all sent, which takes minutes for a new sharing; it was lost if the app was closed before. It now leaves at once, is kept until it could be sent, and the invited phone looks for it without waiting for its own sync.
- Someone who leaves a group no longer stays among its members. The others first see "has left the group" next to the name; the name goes, and the access to the folder with it, once the phone of the group's creator has synced.
- Leaving needs a network now, so that the others are told. Without one the app says so and you stay in the group.

### Good to know
- Every phone of the group needs this version. Someone who left with an earlier version told nobody: the creator removes them with "Exclude".
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta13 (2026-12-29, encrypted folders, LilyPad Bridge)

### New features
- Encrypted folders: a long press on a folder of the first level, then "Encrypt the folder". Its notes, pictures and names are encrypted on the phone; Murena, its website and other note apps can no longer read them. On the phone nothing changes: search, links, sharing, trash. "Decrypt the folder" puts it back.
- A recovery key, shown with the first encrypted folder, opens them on another phone. **Write it down**: without the phone or the key, the notes are lost.
- LilyPad Bridge, a program for Windows and Linux: a readable copy of the encrypted folders on the computer, for Obsidian or another editor, kept in step both ways. Paired by QR code. It works with the folder the Murena desktop client syncs, and makes no network request of its own.
- A folder shared with a group and encrypted is encrypted for each member too, with their own key (from this version on).

### Fixes
- Two deletions of the same name within one second: the second one had a changed name in the trash, and came back under it. It now keeps its name.

### Good to know
- Readable copies from before stay in `LilyPad/trash`, in Murena's deleted files and in its file versions: empty them on the website.
- Try it first with a folder of copies. Every phone of the account needs this version: an older one shows encrypted folders as unreadable files.
- The guided tour has a page about it.
- Tested with unit and Robolectric tests, and the bridge once on Windows with made-up folders; never on a phone nor with a real Murena server.

## 0.1.0-beta12 (2026-12-29, folders by a long press, recipes that ask, shorter menus)

### New features
- A long press on a folder also renames or moves it, with all it holds. It moves in one go on the server, so files the phone does not know of yet come along. The links of its notes that lead out of it are written again. A shared folder stays shared under its new name or place; the app asks before a folder goes into or out of a shared one.
- "+", "Recipe" asks for the ingredients one by one, each with its quantity, then for the recipe. The ingredients of the other recipes are proposed as you type, then the quantities they give. The note is made when you save.
- "+" also makes a folder.

### Improvements
- "Send ingredients": each quantity is sent apart from the name (`farine × 200 g`), so that FrogTick puts it in its own field. More ways of writing a quantity are understood: "4 cuil. à soupe huile", "2 c a soupe de sucre", "Sucre 45 g", "12,5 cl + 25 cl d'eau".
- Shorter menus: "Sync now" is gone (pulling the list down does the same); "New folder" is under "+"; "Delete the folder", and "Move to" in a note, are by a long press.
- The guided tour has three new pages: notes and folders, recipes, sharing.
- The tour and the sign-in text say what the members of a group can reach: only the folder shared with that group. That an app password opens a whole account concerns your own phone only.
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta11 (2026-12-29, menu, deleting folders)

### New features
- A folder can be deleted with all it holds: long press on it, or "Delete the folder" in the menu when it is open. It goes whole to `LilyPad/trash`; its files can be restored from "Trash". A file changed on the server meanwhile is kept, with its folder. A shared folder is refused until sharing is stopped; for a folder inside a shared one, the question says that the other members lose it too.
- "About" in the menu, as in HopMap and FrogTick: version, licence, licences of the bundled libraries. They left Settings.

### Improvements
- "Guided tour" is the first entry of the menu and left Settings.
- "Conflicts" is in the menu only when there are some, in red with their number; the three dots are then orange.
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta10 (2026-12-28, account and groups, faster sync)

### Improvements
- The menu entry "Groups" is now "Account and groups", the same screen as in HopMap and FrogTick: the account first, with sign in and sign out, then the groups and their shared folders.
- The account section left Settings: sign in and out under "Account and groups". Signing out does what it did: the copy of the notes leaves the phone, changes not sent are kept, groups are paused.
- Syncing asks the server for several folders and files at once (setting, 4 by default; 1 asks one at a time).
- Pulling down only lists the folders that changed; every folder is listed again once a day (setting).
- Shared folders: every file is looked into again once a day instead of every hour, and an unchanged round asks a little less.
- Settings are laid out as in the other Pond apps: everyday settings first, the journal and the numbers behind "Show advanced settings".

### New features
- Shared folders, the folders and notes in them, and shared notes in search results carry the group sign.
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta9 (2026-12-28, account and group signs)

### New features
- Two small signs under the title bar of the main screen, as in HopMap and FrogTick: Murena account, then group. Blue when connected or in a group, struck grey when not; a tap says it in words.

## 0.1.0-beta8 (2026-12-28, your notes folder)
- The app now uses the folder "Notes", where Murena keeps your notes, and may write in it (Settings can make it read-only). The folder is made at the first write if it is not there.
- Updating: a phone that only had "Notes-test" moves to "Notes", after sending what was not sent. A folder you chose yourself is kept. Nothing is deleted or moved on your account.
- Shared folders follow: they are copied into "Notes", under "name (2)" when "Notes" already has a different folder of that name.
- The folder cannot be changed while changes are not sent.

## 0.1.0-beta7 (2026-12-27, recipe template)
- "+" now asks: a blank note or a "Recipe" note, with the title, "Ingredients" (first item ready to fill) and "Recipe" headings (in French "Ingrédients" and "Recette").
- "Send ingredients" never sends empty lines or empty list items.

## 0.1.0-beta6 (2026-12-27, send a recipe's ingredients)

- "Send ingredients" in a note's menu: the lines under an "Ingredients" (or "Ingrédients") heading, sub-headings included, all ticked. Untick what you have and send the rest to FrogTick (0.1.0-beta12 or later) or any app.
- In the editor, the same takes the selected lines when there is a selection.
- Plain Android sharing: nothing goes through a server. Quantities are not changed for another number of people.
- Tested with unit and Robolectric tests only, never on a phone.

## 0.1.0-beta5 (2026-12-27, shared folders that stopped half way)

**Install it over the version you have, on every phone. Do not uninstall first: what is waiting to be sent is kept and goes out.**

### Fixed
- A member who had no notes folder on the server yet could not send anything ("synchronisation impossible"), and then stopped receiving the shared folder. The folder is now made.
- An upload that fails no longer stops the shared folder from being received.
- A round that stops keeps what it did; the next one goes on. One file that fails no longer stops the others.
- When the server asks to slow down, or a read times out, the app waits and tries again.

### Changes
- A shared folder needs far fewer requests: unchanged files are not asked about again, and a member no longer sends back what it just received.
- The counts of files are shown while syncing and exchanging.
- Failures are written in the journal (Settings), with the server's answer and no names.

### Good to know
- Tested with unit and Robolectric tests against a simulated server only: never on a phone or a real Murena server.

## 0.1.0-beta4 (2026-12-27, stop sharing, photos without their place)

### New features
- A photo inserted from the camera or the gallery loses the data saying where and when it was taken. Its orientation is kept, and the original in the gallery is not touched. A HEIC picture is turned into a JPEG.
- "Stop sharing" for the creator of a group: the group stays, everyone keeps their copy, and changes no longer travel.

### Changes
- The question before many deletions is only asked from 3 files up (and more than 20%).
- Cards show photos the right way up.

### Good to know
- Only pictures inserted from now on are cleaned: those already in your notes keep their data, also when shared.
- Update every phone of a group: beta3 does not understand "Stop sharing".
- Tested with unit and Robolectric tests against a simulated server only: never on a phone or a real Murena server.

## 0.1.0-beta3 (2026-12-27, sharing a folder)

### New features
- Share one folder of notes with a group (Groups, "Share a folder"). Each member gets it as an ordinary folder of their notes, and changes, pictures and deletions travel both ways.
- The exchange through the group folder is end-to-end encrypted, names included. Pictures are stored once, under names the server cannot link to their content.
- Pictures kept outside the shared folder are listed first: send them too, or not.
- Changes on different lines are merged; else both versions are kept, the same way on every phone. A change beats a deletion. Deleted notes go to each member's trash.
- Excluding a member changes the key; what is shared is written again with it.

### Good to know
- The plain copies in each member's notes folder can be read by Murena.
- Sharing needs writing allowed in the notes folder (the folder "Notes-test", or your explicit permission).
- A shared folder is told by its name: renaming it on one phone stops its exchange there, and deletes nothing for the others. Renaming a note inside it is, for the others, a deletion and a new note.
- A member who leaves or is excluded keeps the copy they have.
- Many deletions are asked about twice: in Groups for the shared folder, and on the main screen when they are also more than 20% of all your notes.
- Tested with unit and Robolectric tests against a simulated server only: never on a phone or a real Murena server.

## 0.1.0-beta2 (2026-12-27, writing and groups)

### New features
- Editor on the note's source: highlighting, toolbar (heading, bold, list, checkbox, table, code, link, picture), undo and redo, saved as you type.
- Tick checkboxes directly in the read view.
- New note and folder, rename, move, delete. Pictures from the gallery or the camera, put in the nearest "resources" folder.
- Two-way sync: changes on different lines are merged; when the same lines changed, both versions are kept (menu Conflicts).
- Previous versions of each note on the phone (10, for 30 days). Deleted notes go to LilyPad/trash on your account (menu Trash).
- A sync that would remove more than 20% of the notes stops and asks.
- Pins are shared between your phones, in LilyPad/state.json.
- Groups: create, invite, join, verify members, exclude, leave, delete. Sharing a folder with a group comes next.

### Good to know
- The app writes in the folder "Notes-test" only. Any other folder stays read-only until you allow writing in it (Settings), and the permission is forgotten when you change folder.
- Changes not sent yet stay on the phone through a sign-out, for the same account and folder.
- Tested with unit and Robolectric tests against a simulated server only: never on a phone or a real Murena server.

## 0.1.0-beta1 (2026-12-27, first beta, reading only)

### New features
- Sign in to a Murena account and copy the notes folder to the phone, readable without a network. The folder is "Notes-test" at first; change it in Settings.
- Folders and cards with an excerpt and the first picture, compact view, pinned notes, sorting by last change, title, creation or recently opened, remembered per folder.
- Read view: headings that fold, outline, tables, code, checkboxes (shown, not tickable yet), math, Mermaid diagrams, links between notes and [[wiki]] names, pictures, find in note.
- Search: title first, then headings, then text; accents ignored, a typo forgiven; opens at the first match.
- A guided tour, settings, a journal to save to a file. English and French, light and dark.

### Good to know
- This version never writes, moves or deletes anything on the server. There is no editing and no sharing yet.
- Notes are not encrypted on Murena: do not count on them being private from the server.
- Not yet tried on a phone or against a real Murena server.
