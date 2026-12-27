# LilyPad Notes - what's new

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
