# LilyPad Notes — workplan

Design: `docs/DESIGN.md` (approved by the owner). Device items are ticked only after the owner confirms them (`checklist.md`).
Each phase ends with a published beta and owner tests in `checklist.md`.

## 0. Setup
- [x] Repo, `:core` + `:app`, CI, release signing key, AGENTS.md (same working process as the sibling apps) (0.1.0-beta1)

## 1. Read (beta1) — the app writes nothing to the server
- [x] pond-kit: second own folder, server date in listings (pond-kit v0.3.1, unit tested)
- [ ] Rerun HopMap unit tests against pond-kit v0.3.1 (design section 9; FrogTick: 123 tests passed on 2026-12-27; HopMap: run interrupted, main sources compiled)
- [ ] Sign in, one-way sync of the notes folder (built in 0.1.0-beta1; owner tests lp3, lp8, lp9)
- [ ] Folders and cards, compact view, pins (local), sorting (built in 0.1.0-beta1; owner test lp6)
- [ ] Read view: tables, code, checkboxes (display), math, Mermaid, links, outline, folding, images (built in 0.1.0-beta1; owner tests lp4, lp7)
- [ ] Search: ranked, extracts, typo tolerance, match jumping (built in 0.1.0-beta1; owner test lp5)

Left for later, not in beta1:
- [ ] Conflicts screen, with the sync client's "conflicted copy" files (with phase 2)
- [ ] Sync in the background (beta1 syncs on opening and on pull)
- [ ] Footnotes and Obsidian callouts in the read view (shown as plain text / quotes)

## 2. Write and groups (beta2) — on `Notes-test` first
- [ ] pond-kit: move (conditional put is there since 0.2.2), new tag
- [ ] Writing allowed in `Notes-test` only; any other notes folder stays read-only until "allow writing in this folder" is turned on and confirmed (off by default, off again when the folder changes)
- [ ] Editor (highlighting, toolbar, undo/redo, autosave), checkbox ticking in the read view
- [ ] New note and folder, rename, move, delete, insert image (gallery or camera)
- [ ] Two-way sync, merge of changes on different lines, conflict copies, previous versions, trash, mass-delete stop (one test for each rule of design section 6)
- [ ] Conflicts screen (also the sync client's "conflicted copy" files), Trash screen, status of each note
- [ ] Pins in `LilyPad/state.json`
- [ ] Groups screen from pond-kit: sign-in reuse, create, invite, accept, verify members, exclude, leave, delete (no folder sharing yet)

## 3. Share (beta3)
- [ ] Share a folder with a group (`Notes/<name>` for each member), encrypted objects and image blobs
- [ ] Referenced pictures outside a shared subfolder listed before sharing
- [ ] Merge and deletions between members (deletions go to each member's trash), key rotation

## 4. Locked folders and desktop bridge (beta4)
- [ ] Encrypted format for files and names, key storage on the phone, optional recovery key
- [ ] Lock / unlock a folder, warning about old readable copies
- [ ] Bridge: QR pairing, plain local copy, two-way, conflicts, unpair
