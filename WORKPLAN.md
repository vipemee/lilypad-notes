# LilyPad Notes — workplan

Design: `docs/DESIGN.md` (draft, awaiting owner approval). Nothing below starts before approval.
Each phase ends with a published beta and owner tests in `checklist.md`.

## 0. Setup
- [ ] Repo, `:core` + `:app`, CI, release signing key, AGENTS.md (same working process as the sibling apps)

## 1. Read (beta1) — the app writes nothing to the server
- [ ] pond-kit: second own folder, server date in listings
- [ ] Sign in, one-way sync of the notes folder
- [ ] Folders and cards, compact view, pins (local), sorting
- [ ] Read view: tables, code, checkboxes (display), math, Mermaid, links, outline, folding, images
- [ ] Search: ranked, extracts, typo tolerance, match jumping

## 2. Write (beta2) — on `Notes-test` first
- [ ] pond-kit: conditional put, move
- [ ] Editor, checkbox ticking, new / rename / move, insert image
- [ ] Two-way sync, merge, conflicts, previous versions, trash, mass-delete stop
- [ ] Pins in `LilyPad/state.json`

## 3. Share (beta3)
- [ ] Share a folder with a group, encrypted objects and image blobs
- [ ] Merge and deletions between members, key rotation

## 4. Locked folders and desktop bridge (beta4)
- [ ] Encrypted format for files and names, key storage on the phone, optional recovery key
- [ ] Lock / unlock a folder, warning about old readable copies
- [ ] Bridge: QR pairing, plain local copy, two-way, conflicts, unpair
