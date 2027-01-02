# LilyPad Notes - checklist (owner tasks)

- [ ] **lp1** Back up the folder `%USERPROFILE%\.lilypad-signing` somewhere safe (not on GitHub). Without it no update of LilyPad Notes can ever be published.

## Try the first beta (0.1.0-beta1)

Get it from https://github.com/vipemee/lilypad-notes/releases (or Obtainium, with "Include prereleases"). It has never run on a phone. It only reads: nothing on your account can be changed by it.

- **lp2** (retired in beta8: no copy folder any more)
- [ ] **lp3** Install on the beta phone, go through the tour (in French, say what to change), sign in. Pull down to sync: the folders and notes of `Notes` appear.
- [ ] **lp4** Open notes: pictures (also those in a `resources` folder), tables, code, checkboxes, math, diagrams, links between notes, outline, folding, find in note. Try the dark theme. Note anything that is shown differently from your usual editor.
- [ ] **lp5** Search: a word in a title, in a text, without its accents, with one wrong letter. Tap a result: it opens at the word, the arrows go to the next one.
- [ ] **lp6** Pin a note, change the sort order of a folder, switch to compact view, close the app and reopen it.
- [ ] **lp7** Airplane mode: the notes and their pictures still open.
- [ ] **lp8** Change a note on the computer (or in Murena Drive), pull down to sync: the change shows. Delete a test note there: it goes from the phone.
- **lp9** (retired in beta8: replaced by lp41)
- [ ] **lp10** If something fails: Settings, "Save the journal to a file", and pass it on (it holds no note names or content).

## Try the second beta (0.1.0-beta2): writing and groups

It has never run on a phone nor against a real Murena server. Use test notes for these tests.

- [ ] **lp12** Update (Obtainium or the release page). The notes and pins of beta1 are still there.
- [ ] **lp13** Edit a note: type, use each toolbar button, undo, redo, leave with Back. Check the result on the computer (or Murena Drive). Tick a checkbox in the read view and check it there too.
- [ ] **lp14** New note, new folder, rename, move a note with pictures (they still show), delete. The deleted note is in `LilyPad/trash` on Murena Drive; restore it from the menu Trash.
- [ ] **lp15** Insert a picture from the gallery and one from the camera. Both appear on the computer, in a `resources` folder.
- [ ] **lp16** Airplane mode: change two notes (marked "Not sent"), switch the network back on, pull down.
- [ ] **lp17** Change the same note on the phone (offline) and on the computer: first on different lines (merged), then on the same line (a conflict copy appears, menu Conflicts).
- [ ] **lp18** With test notes, delete at least 3 and more than a fifth of all notes on the computer, pull down: the phone asks before removing them.
- **lp19** (retired in beta8: `Notes` is writable by default; see lp44)
- [ ] **lp20** Groups (needs a second account and phone, or ask a relative): create, invite, join, compare the safety numbers, exclude or leave, delete.
- [ ] **lp21** With Obsidian or your usual editor on the computer, check that edited notes look unchanged apart from your edit (line endings, header between `---`).

## Try the third beta (0.1.0-beta3): sharing a folder

It has never run on a phone nor against a real Murena server. It needs two accounts and two phones.

- [ ] **lp22** Put a test folder with a few notes and pictures in `Notes`. In Groups, create a group, invite the second account, check the safety numbers, then "Share a folder". The second phone gets the folder, pictures included.
- [ ] **lp23** Change a note on each phone, on different lines then on the same line. Add a note, move one, delete one (the other phone has it in its trash).
- [ ] **lp24** Change a note of the shared folder on the computer: after the phone has synced, the other member gets it.
- [ ] **lp25** With a note that shows a picture kept outside the shared folder: it is listed when sharing; try "send them too".
- [ ] **lp26** Exclude the second account (or have it leave): it keeps its copy and gets no more changes.
- [ ] **lp27** In Murena Drive, look into `LilyPad`: the group folder holds only unreadable files.

## Try the fourth beta (0.1.0-beta4)

It has never run on a phone nor against a real Murena server. Install it on both phones.

- [ ] **lp28** With the camera's location tags turned on, insert a photo from the camera and one from the gallery (one taken holding the phone upright). On the computer: no location in the file's properties, and the photo is the right way up, in the note and on the card. The gallery original still has its location.
- [ ] **lp29** If your phone saves HEIC pictures, insert one: it arrives as a JPEG, the right way up.
- [ ] **lp30** Groups, "Stop sharing": the group stays, both phones keep their notes, a later change does not travel, and the other phone says sharing has stopped.
- [ ] **lp31** Then share the same folder again: the other phone gets it as a new folder, next to its old copy.

## Try the fifth beta (0.1.0-beta5): the shared folder that stopped

- [ ] **lp32** Before updating the invited phone, save its journal (Settings, "Save the journal to a file") and pass it on.
- [ ] **lp33** Update both phones over the installed version (do not uninstall). Open the app on the creator's phone first and wait until the counts are gone, then on the invited phone. All notes arrive, and "not sent" goes back to nothing.
- [ ] **lp34** Check that the notes are also on the invited account in Murena Drive (folder `Notes`).
- [ ] **lp35** If it still stops: save the journal of both phones, and note the message and the counts shown.

## Try the sixth beta (0.1.0-beta6): ingredients

With FrogTick 0.1.0-beta12 installed.

- [ ] **lp36** In a recipe with an "Ingrédients" heading (and sub-headings), menu "Envoyer les ingrédients", untick two, send to FrogTick: choose a new list, then send again to the same list. Quantities are in the quantity field and nothing is listed twice.
- [ ] **lp37** In the editor, select a few lines and send them.

- [ ] **lp38** (beta7) Tap "+", choose "Recipe", give a name: the note opens with the title, "Ingrédients" (cursor on the empty item) and "Recette". "Blank note" still gives an empty note.
- [ ] **lp39** In a new recipe, "Send ingredients" says no lines are found; after filling two items and leaving one empty, only the two are offered.

## Try the eighth beta (0.1.0-beta8): the folder `Notes`

Before updating: keep a copy of your `Notes` folder (download it from Murena Drive). Update both phones over the installed version (do not uninstall).

- [ ] **lp40** On each phone, before updating, open the app and wait until nothing is "not sent".
- [ ] **lp41** After updating: a message says the app now uses `Notes`; your notes are listed; `Notes-test` is unchanged in Murena Drive. Check the time of the first sync, scrolling and search.
- [ ] **lp42** The shared folder: open the creator's phone first, then the invited one. It is in `Notes` on both accounts (with "(2)" only where `Notes` already had a different folder of that name). Change a note on each phone: it reaches the other.
- [ ] **lp43** New note, edit, delete a test note: check them in `Notes` on the computer; the deleted one is in `LilyPad/trash`.
- [ ] **lp44** Settings, "Writing": make `Notes` read-only, check nothing can be edited, then allow it again.
- [ ] **lp45** When all is well, delete the former `Notes-test` folder yourself if you no longer want it.

## Try the ninth beta (0.1.0-beta9): account and group signs

It holds all of beta8: do lp40 to lp45 with it.

- [ ] **lp46** On the main screen, under the title bar: two signs (account, group), looking and placed like those of HopMap and FrogTick, and no location sign. Signed in and in a group: both blue; in no group or signed out: struck grey. Tap each: it says the state in words (check the French). Join or leave a group and come back: the sign follows.

## A second copy of a shared folder, "name (2)" (2026-12-28)

beta8 makes it when "Notes" already has a folder of that name whose files differ from the shared ones. The group then shares "name (2)", and changes made in the other folder reach nobody.

- [ ] **lp47** Decided by the owner on 2026-12-28: "share famille again". Still to do, on the phone that shares the folder: (1) "Account and groups" (menu "Groups" before 0.1.0-beta10), "Stop sharing"; (2) wait for the sync to finish; (3) delete "famille (2)" as a whole folder (in the app from 0.1.0-beta11); (4) on the other phone, sync until it says sharing has stopped, then delete its old copy of the shared folder, else the new one arrives there as "(2)"; (5) share "famille". Before "Stop sharing", do not delete, move or rename single notes inside "famille (2)" (a few deletions would reach the others).

## Try the tenth beta (0.1.0-beta10): speed, Settings, shared signs

- [ ] **lp48** Pull down twice in a row: the second time is nearly immediate. Change a note on the computer (also one several folders deep), pull: it arrives. Note how long the first sync and the shared folder take.
- [ ] **lp49** Settings: the everyday settings, then "Show advanced settings" with the journal and the numbers; compare with FrogTick. Check the French.
- [ ] **lp50** The shared folder, its folders and notes, and search results show the group sign, on both phones; other folders and notes do not. After "Stop sharing" the sign goes.

## Questions

- [ ] **lp11** Which folder does Murena Notes use on your account, and do its subfolders show as categories there? (design section 10)

## Account and groups (0.1.0-beta10)

- [ ] **lp51** Menu "Account and groups": the account first, then the groups with "Share a folder". Settings has no account section any more. Sign out (the text says the copy of the notes is removed and groups are paused), sign in again: notes and groups come back. Look in French too.

## Try the eleventh beta (0.1.0-beta11): menu, deleting a folder

- [ ] **lp52** Make a test folder with two notes and a picture. Long press on it, "Delete the folder": it goes, on the computer it is in `LilyPad/trash`, and "Trash" in the app restores a note. Try it on a shared folder: the app refuses and says why.
- [ ] **lp53** Menu (three dots): "Guided tour" first, "About" last with version and licences; neither is in Settings any more. Look in French too.
- [ ] **lp54** Without conflicts, no "Conflicts" in the menu. With one (the same line changed on the phone and the computer before a sync): three dots orange, "Conflicts to resolve (1)" in red; delete the copy: both go.

## Try the twelfth beta (0.1.0-beta12): folders, recipes, menus

- [ ] **lp55** Long press on a test folder: rename it, then move it into another one. On the computer it has moved with all its files, and nothing is in `LilyPad/trash`. Its pictures still show.
- [ ] **lp56** Rename the shared folder on one phone, sync both: the other phone keeps its own name for it, nothing is deleted or doubled, and a change on each side still arrives.
- [ ] **lp57** "+", "Recipe": type "far", take "farine", then a quantity from the list; add two more ingredients, one new; "Next", write the recipe, "Save". The note reads well, also on the computer. Turn the phone half way: nothing is lost.
- [ ] **lp58** Send the ingredients of that recipe, and of an older one, to FrogTick: every quantity is in the quantity field and none in the name. Write down the lines that are read wrongly.
- [ ] **lp59** The menus: no "Sync now", "New folder" or "Delete the folder" in the list's, no "Move to" in a note's.
- [ ] **lp60** Go through the guided tour in French (three new pages) and read the sign-in text under "Account and groups" when signed out: is it now clear that the members of a group only reach the shared folder?

## Try the thirteenth beta (0.1.0-beta13): encrypted folders, LilyPad Notes Desktop

Use a folder of copies, not your only ones. Update every phone of the account first.

- [ ] **lp61** Long press on the test folder, "Encrypt the folder". Write down the recovery key. After the sync, the notes read as before on the phone, and the Murena website shows only names ending in `.lilypad` (and `lilypad-locked.json`).
- [ ] **lp62** In it: edit, make, rename, move out (the app asks), delete a note, add a photo, restore one from the trash. All is right after a sync.
- [ ] **lp63** On a second phone of the same account: the folder has a padlock and asks for the recovery key; with it, the notes come.
- [ ] **lp64** Share the encrypted folder with a group (both phones on beta13): the member reads it, and on the member's Murena website it is encrypted too.
- **lp65** (replaced: it was about the first bridge; see the tests of [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md))
- **lp66** (replaced: it was about the first bridge; see the tests of [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md))
- **lp67** (replaced: it was about the first bridge; see the tests of [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md))
- **lp68** (replaced: it was about the first bridge; see the tests of [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md))
- [ ] **lp69** "Decrypt the folder": the notes are ordinary files again on the website.

## Try the fourteenth beta (0.1.0-beta14): leaving a group, what a group shares

Update every phone of the group first.

- [ ] **lp70** A member leaves the group. On the creator's phone, pull "Account and groups" down: the name is gone. On a third phone, if there is one: "has left the group", then gone once the creator's phone has synced.
- [ ] **lp71** Invite that person again: the invitation arrives, and they are back in the group once.
- [ ] **lp72** Someone who left before this version is still shown: the creator removes them with "Exclude".
- [ ] **lp73** Each group shows "Shared with this group" and the name of its folder only.
- [ ] **lp74** Create a group, share a large folder, and invite someone while the notes are being sent: the name shows at once, "Invited, waiting for their answer" within seconds, and the invitation arrives on the other phone. "Cancel" takes one back.
- [ ] **lp75** Settings, "Share the journal": send it to yourself. No note name in it.

## Try the fifteenth beta (0.1.0-beta15): false conflicts, background sync, joining a group

Update every phone of the group first.

- [ ] **lp78** One person edits a note of the shared folder: type, switch the screen off or leave the app at once, come back and type on in the same line, a few times, also in airplane mode. No "Conflicts" in the menu, on any phone of the group.
- [ ] **lp81** Menu "Conflicts", tap a copy, "Open the copy" and "Open the other version" to compare, then "Keep the version of the copy": the note has that text, the copy is gone on every phone of the group.
- [ ] **lp79** Close LilyPad Notes. Change a note on the Murena website. About 30 minutes later (more if the phone is at rest), turn the network off and open the app: the change is there.
- [ ] **lp80** (both phones on beta15) Invite someone to a group that shares a folder, then close LilyPad Notes on your phone, leaving it on and connected. The other person accepts: "Joining the group…", never "approve", and the folder comes within a few minutes (longer for a large folder) without anyone opening your app.

## Try the sixteenth beta (0.1.0-beta16): group colours, group folders, recipes, recovery key

Update every phone of the group first, and every phone of the same Murena account together.

- [ ] **lp76** Settings, "Recovery key", "Copy": the key stays on screen; paste it into your password manager, or into "Enter a recovery key" on the second phone: it is accepted.
- [ ] **lp77** With two groups sharing a folder each: the two folders, their notes and the search results have a group icon of a different colour, the one shown for the group under "Account and groups". Tap "Group colour" and choose another: the icons follow. Also look at it in the dark theme.
- [ ] **lp82** Open a recipe: its menu has "Send ingredients". Open a note that is not one: it does not. In the editor, type a heading "## Ingrédients" in a note: the choice appears in the menu; take the heading out, it goes.
- [ ] **lp83** On the Murena website of someone who was invited to a group, after a sync: the folder with a long name of letters and digits is no longer at the top of the files but in `LilyPad`, and the shared notes still sync both ways. Leaving the group takes it away there; the creator's notes stay.

## Try the seventeenth beta (0.1.0-beta17): LilyPad Notes Desktop

The app itself is the same as in beta16.

- **lp84** (replaced: it was about the first bridge; see the tests of [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md))

## Try the eighteenth beta (0.1.0-beta18): associated device

The program for the computer has its own tests, in [lilypad-notes-desktop](https://github.com/vipemee/lilypad-notes-desktop/blob/main/checklist.md).

- [ ] **lp85** Menu, "Appareil associé": the same order and wording as in HopMap. Is it clear what LilyPad Notes Desktop is for and where to get it? "Ouvrir dans le navigateur", "Copier l’adresse" and "Envoyer les deux adresses" work.
- [ ] **lp86** "Associer LilyPad Notes Desktop…" with LilyPad Notes Desktop showing its code: Android asks for the camera, the scanner stands upright and reads the code, both screens show the same six digits. "Identique": the computer goes on within seconds and is listed. "Dissocier…" takes it away.
- [ ] **lp87** The same with the phone's camera app: it opens LilyPad Notes on the six digits.
- [ ] **lp88** Pair while no folder is encrypted, then encrypt one: the computer reads it after the phone's sync.
- [ ] **lp89** In a note, insert a picture, "Take a photo" (before allowing the camera, or after taking it away in Android's settings): Android asks. Refuse: a message says what to do. Allow: the camera opens and the photo is in the note.

## Try the nineteenth beta (0.1.0-beta19): quantities for more people, sending a note

- [ ] **lp90** Open a recipe that says "Pour 4 personnes", menu, "Adapter les quantités": 4 is already there; ask for 6. The ingredients change, a line at the top says so, "+" and "−" go on, "✕" goes back. Close and open the note: it is as before. Are the quantities right in your own recipes?
- [ ] **lp91** The same with a recipe that does not say for how many it is: the app asks. "Envoyer les ingrédients" while it is adapted sends the adapted quantities.
- [ ] **lp92** Menu of a note, "Envoyer la note", "PDF": the choice of the app comes, and the PDF received is on white paper, complete, with its pictures. Try a note of several pages and a dark phone. If Android's print screen comes instead, tell us. "Markdown" sends the `.md` file.
- [ ] **lp93** Phone in dark mode, open a very short note: one background colour down to the bottom of the screen.

## Try the twentieth beta (0.1.0-beta20): LilyPad Notes Desktop, recipes for how many people

- [ ] **lp94** Menu, "Appareil associé": it says "LilyPad Notes Desktop", the title and buttons are not cut off, your computer is still listed, and both addresses open the right page.
- [ ] **lp95** New recipe: "Pour combien de personnes ?" comes first. Enter 4 and finish: the note says "Pour 4 personnes" and "Adapter les quantités" starts from 4. With another recipe leave it empty: nothing is written about it.

## Try the twenty-first beta (0.1.0-beta21): the look of a new recipe

- [ ] **lp96** New recipe for 4, two ingredients, three steps on three lines: the note has 🍽️ in its title, "🛒 Ingrédients", "👥 **Pour 4 personnes**" and "🍳 Recette", and the steps are numbered. "Envoyer les ingrédients" sends the two ingredients only, and "Adapter les quantités" starts from 4.
