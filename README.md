# LilyPad Notes

Your Markdown notes from a Murena / Nextcloud notes folder, on Android. No Google services, no ads, no trackers. A sibling of [HopMap](https://github.com/vipemee/hopmap) and [FrogTick](https://github.com/vipemee/frogtick).

**Early beta, reading only: not yet proven on a phone or a real Murena server.** This version never writes, moves or deletes anything on the server.

## Features
- A copy of the notes folder on the phone, readable without a network.
- Folders and cards, compact view, pinned notes, sorting per folder.
- Read view: foldable sections and outline, tables, code, checkboxes, math, Mermaid, links between notes, pictures, find in note.
- Ranked offline search that ignores accents and forgives a typo.
- English and French, light and dark.

Editing (beta2), folders shared with a group (beta3) and locked folders (beta4) are planned: see [WORKPLAN.md](WORKPLAN.md).

## Install
Android 8 or later. Download the APK from [Releases](https://github.com/vipemee/lilypad-notes/releases), or add `https://github.com/vipemee/lilypad-notes` to [Obtainium](https://github.com/ImranR98/Obtainium) with "Include prereleases" turned on.

## Privacy and security
- Notes are **not encrypted**: Murena can read them.
- The app password gives technical access to your whole account: Nextcloud cannot limit it to a folder. The app only reads your notes folder.
- The copy on the phone is in the app's private storage, left out of backups, and removed at sign-out.
- A note cannot run code or load anything from the network. A web picture is fetched only when you tap it.

## Build
Needs JDK 17, Android SDK 37 and [pond-kit](https://github.com/vipemee/pond-kit) cloned next to this folder.

    ./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug

## Layout
- `core/`: paths, links, note parsing, sync, search, sorting (plain Kotlin)
- `app/`: the Android app; `app/src/main/assets/reader/`: the read view
- `docs/DESIGN.md`: design; [THIRD_PARTY.md](THIRD_PARTY.md): bundled libraries

## License
[AGPL-3.0](LICENSE)
