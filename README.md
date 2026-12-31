# LilyPad Notes

Your Markdown notes from a Murena / Nextcloud notes folder, on Android. No Google services, no ads, no trackers. A sibling of [HopMap](https://github.com/vipemee/hopmap) and [FrogTick](https://github.com/vipemee/frogtick).

**Early beta: not yet proven on a phone or a real Murena server.** It reads and writes the folder `Notes` (it can be made read-only); any other folder is read-only until you allow writing in it. Keep a copy of your notes elsewhere.

## On your computer: LilyPad Notes Desktop
[LilyPad Notes Desktop](https://github.com/vipemee/lilypad-notes-desktop) is a free program for Windows and Linux. It signs in to your Murena account and keeps all your notes in a folder of your computer, encrypted folders readable there; a change made on either side goes to the other.

- **Why**: to write with a keyboard, in Obsidian or any other editor. It is also the only way to read your encrypted folders on a computer.
- **When you do not need it**: you only use your phone, or the Murena desktop client already copies your notes and none of your folders is encrypted.
- **Where**: download it on the computer from its [release page](https://github.com/vipemee/lilypad-notes-desktop/releases); there is nothing to install. How to use it: [its guide](https://github.com/vipemee/lilypad-notes-desktop#readme).
- **Encrypted folders**: it shows a QR code. On the phone: menu, "Associated device", "Pair LilyPad Notes Desktop…".

## Features
- A copy of the notes folder on the phone, readable without a network.
- Folders and cards, compact view, pinned notes, sorting per folder.
- Read view: foldable sections and outline, tables, code, checkboxes, math, Mermaid, links between notes, pictures, find in note.
- Ranked offline search that ignores accents and forgives a typo.
- Editor with toolbar, undo/redo and autosave; checkboxes tick in the read view; new, rename, move, delete, for notes and folders; pictures from the gallery or camera.
- Two-way sync with merge, conflict copies, previous versions, a trash, and a question before many notes are removed.
- Groups of accounts with safety numbers, each able to share one folder of notes, end-to-end encrypted on the way.
- Recipes: the app asks for how many people it is and for the ingredients, proposes those of your other recipes with their quantities, then asks for the recipe.
- Show a recipe for more or fewer people, without changing the note.
- Send a note as a PDF or a Markdown file.
- Send a recipe's ingredients to FrogTick or any app that takes text (a recipe is a note with an "Ingredients" heading).
- English and French, light and dark.
- Encrypted folders: Murena sees neither their notes nor their names. A recovery key opens them on another phone.

## Install
Android 8 or later. Download the APK from [Releases](https://github.com/vipemee/lilypad-notes/releases), or add `https://github.com/vipemee/lilypad-notes` to [Obtainium](https://github.com/ImranR98/Obtainium) with "Include prereleases" turned on.

## Privacy and security
- Notes are **not encrypted** unless you encrypt their folder (long press on a folder of the first level): Murena can read the others. What it still sees of an encrypted folder is written in [docs/LOCKED.md](docs/LOCKED.md).
- Without the phone, only the recovery key opens the encrypted folders. Nobody can give it back.
- The copy LilyPad Notes Desktop keeps on your computer is not encrypted: protect the computer's disk. It gets the keys of the encrypted folders only once you have compared six digits on both screens.
- The camera is asked for when you take a photo for a note or scan the QR code of a computer, never otherwise.
- The app password gives technical access to your whole account: Nextcloud cannot limit it to a folder. The app limits itself to your notes folder and its own folder `LilyPad`. This concerns your own phone and account: the members of a group never receive that password and can only reach the folder shared with the group.
- The copy on the phone is in the app's private storage, left out of backups, and removed at sign-out; changes not sent yet are kept until you sign in again.
- A note cannot run code or load anything from the network. A web picture is fetched only when you tap it.

## Build
Needs JDK 17, Android SDK 37 and [pond-kit](https://github.com/vipemee/pond-kit) cloned next to this folder.

    ./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug

## Layout
- `core/`: paths, links, note parsing, sync, merge, pending changes, search, sorting (plain Kotlin)
- `app/`: the Android app; `app/src/main/assets/reader/`: the read view
- `docs/DESIGN.md`: design; `docs/LOCKED.md`: the format of encrypted folders, shared with [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop); [THIRD_PARTY.md](THIRD_PARTY.md): bundled libraries

## License
[AGPL-3.0](LICENSE)
