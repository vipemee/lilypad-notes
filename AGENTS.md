# AGENTS.md — LilyPad Notes

## Product principles

Open-source (AGPL-3.0) Markdown notes on Android, read from the Murena Notes folder. Third "Pond" app after HopMap and FrogTick. English and French, no Google services, F-Droid rules. Spec: `docs/DESIGN.md`; plan: `WORKPLAN.md`.

## Project conventions

- `:core` is plain Kotlin (paths, links, note parsing, sync, merge, pending changes, search, sorting), unit tested; `:app` the Android screens. Account and sign-in come from [pond-kit](https://github.com/vipemee/pond-kit), checked out next to this folder; CI builds with the tag named in `.github/workflows/release.yml`.
- pond-kit is shared with FrogTick and HopMap: change it on a branch of its own, keep their behaviour, run its tests, publish a new tag.
- Numbers the app goes by are settings (`Settings.kt`), not constants.
- **The real notes are never touched by development.** Tests use the synthetic notes of `app/src/test/resources/fixture`. No personal data or secrets in this public repository.
- Writing: `Notes-test` only, unless the user allows another folder (`Prefs.writable`). Enforced by the folder declared to pond-kit and by `Guard.kt`, which also forbids any deletion in the notes folder or the trash; `GuardTest` checks it.
- The data-safety rules of design section 6 each have a test (`WriteTest`, `WritingTest`, `GuardTest`): keep it so.
- A change is made from the version the user saw (`Opened`), never from whatever the copy holds when it is saved.
- A note is untrusted: raw HTML off, strict content policy, no network from the read view (`assets/reader`, `ReaderPage.kt`). Bundled libraries are pinned and listed in `THIRD_PARTY.md`.
- Build: `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` (JDK 17, Android SDK 37).
- No dev phone: the owner tests published betas; device tests go in `checklist.md`, and device items of `WORKPLAN.md` are ticked only after the owner confirms them.
- Releases: set the version in `app/build.gradle.kts` and `WHATSNEW.md`, then push a tag `vX.Y.Z-betaN`; CI publishes the pre-release. The signing key is in `%USERPROFILE%\.lilypad-signing` and in the repository's secrets, never in git.

## Working process (shared with the sibling projects, keep identical)

All projects follow the same loop, coordinated by a manager session.

1. **Plan first.** Before any development, create or update `WORKPLAN.md` (repo root): add the items you are about to do, with priority. No code before the plan lists it.
2. **Build.** Do the work. When an item is finished and verified, tick it `[x]` in `WORKPLAN.md` (short note: version/commit).
3. **What's new.** Every fix, improvement or new feature is recorded in `WHATSNEW.md` (repo root), grouped Fixes / Improvements / New features, newest first.
4. **Owner tasks go in `checklist.md`.** Whenever you need the owner to act or decide (pair a phone, approve, test on device, provide a secret...), add `- [ ] <task> (why / how)` to `checklist.md` at the repo root (create it if missing). Tick it when done. Never leave an owner need only in chat.
5. **Report to the manager** after each work item: what was done, what got ticked, what is new in `checklist.md`. Offer proposals as numbered items with lettered options (A, B, C...) so the owner can answer in one letter.
6. Cross-project contract changes (file formats, crypto, pairing) must be written in both `WORKPLAN.md` files.
7. **Releases.** To release, only push the tag and let CI create the GitHub release; never create it or upload assets by hand (no `gh release create`, no manual upload).
