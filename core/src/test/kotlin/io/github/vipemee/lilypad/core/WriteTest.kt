package io.github.vipemee.lilypad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class LinesTest {
    @Test fun changesOnDifferentLinesAreBothKept() {
        val base = "a\nb\nc\nd\ne\n"
        assertEquals("A\nb\nc\nd\nE\n", Lines.merge(base, "A\nb\nc\nd\ne\n", "a\nb\nc\nd\nE\n"))
        // Two boxes of one list, next to each other.
        assertEquals("- [x] one\n- [x] two\n", Lines.merge("- [ ] one\n- [ ] two\n", "- [x] one\n- [ ] two\n", "- [ ] one\n- [x] two\n"))
        assertEquals("new\na\nb\nc\nd\ne\nlast\n", Lines.merge(base, "new\n$base", base + "last\n"))
        assertEquals("a\nc\nd\nE\n", Lines.merge(base, "a\nc\nd\ne\n", "a\nb\nc\nd\nE\n"))
    }

    @Test fun theSameChangeIsMadeOnce() {
        assertEquals("a\nB\nc\n", Lines.merge("a\nb\nc\n", "a\nB\nc\n", "a\nB\nc\n"))
    }

    @Test fun changesOfTheSameLinesAreNotMerged() {
        assertNull(Lines.merge("a\nb\n", "a\nmine\n", "a\ntheirs\n"))
        assertNull(Lines.merge("a\n", "a\nmine\n", "a\ntheirs\n"))
        // One removes the lines the other adds to.
        assertNull(Lines.merge("a\nb\nc\n", "a\n", "a\nb\nnew\nc\n"))
    }

    @Test fun aMergeKeepsEndingsAsTheyAre() {
        assertEquals("A\r\nb\r\nC", Lines.merge("a\r\nb\r\nc", "A\r\nb\r\nc", "a\r\nb\r\nC"))
    }

    @Test fun theEditorGivesBackEachLineEnding() {
        val original = "\uFEFF---\r\ncreated: 2026-01-02\r\n---\r\none\r\ntwo\nthree\r\n"
        val e = Editable(original)
        assertEquals("---\ncreated: 2026-01-02\n---\none\ntwo\nthree\n", e.text)
        assertEquals(original, e.restore(e.text))
        assertEquals(
            "\uFEFF---\r\ncreated: 2026-01-02\r\n---\r\nONE\r\ntwo\nthree\r\nfour\r\n",
            e.restore("---\ncreated: 2026-01-02\n---\nONE\ntwo\nthree\nfour\n"),
        )
        val plain = Editable("a\nb")
        assertEquals("a\nb\nc", plain.restore("a\nb\nc"))
    }

    @Test fun aFileThatIsNotUtf8IsNotDecoded() {
        assertNull(Editable.decode(byteArrayOf(0x63, 0xE9.toByte())))
        assertEquals("é", Editable.decode("é".toByteArray()))
    }

    @Test fun oneCheckboxIsSetAndNothingElse() {
        val text = "---\r\ntitle: x\r\n---\r\nList\r\n- [ ] milk\r\n  1. [X] eggs\r\n> - [ ] quoted\r\nno [ ] box\r\n"
        assertEquals(text.replace("[ ] milk", "[x] milk"), Tasks.set(text, 1, true))
        assertEquals(text.replace("[X] eggs", "[ ] eggs"), Tasks.set(text, 2, false))
        assertEquals(text.replace("[ ] quoted", "[x] quoted"), Tasks.set(text, 3, true))
        assertNull(Tasks.set(text, 0, true))
        assertNull(Tasks.set(text, 4, true))
        assertNull(Tasks.set(text, 99, true))
    }

    @Test fun theToolbar() {
        fun run(text: String, a: Int, b: Int, action: Editing.Action) = Editing.apply(text, a, b, action).text
        assertEquals("a **bc** d", run("a bc d", 2, 4, Editing.Action.BOLD))
        assertEquals("# one\ntwo", run("one\ntwo", 1, 1, Editing.Action.HEADING))
        assertEquals("one", run("### one", 4, 4, Editing.Action.HEADING))
        assertEquals("- one\n- two", run("one\ntwo", 0, 7, Editing.Action.LIST))
        assertEquals("- [ ] one", run("- one", 2, 2, Editing.Action.CHECKBOX))
        assertEquals("a\n|  |  |\n| --- | --- |\n|  |  |\n", run("a", 1, 1, Editing.Action.TABLE))
        assertEquals("`x`", run("x", 0, 1, Editing.Action.CODE))
        val link = Editing.apply("see", 0, 3, Editing.Action.LINK)
        assertEquals("[see](https://)", link.text)
        assertEquals("https://", link.text.substring(link.start, link.end))
    }

    @Test fun typingIsUndoneAsAWhole() {
        val h = History(100)
        var text = ""
        fun type(at: Int, removed: String, added: String) {
            h.record(at, removed, added)
            text = text.substring(0, at) + added + text.substring(at + removed.length)
        }
        fun apply(e: History.Edit) {
            text = text.substring(0, e.at) + e.text + text.substring(e.at + e.length)
        }
        "one".forEachIndexed { i, c -> type(i, "", c.toString()) }
        type(3, "", " ")
        type(4, "", "2")
        type(0, "one", "1")
        assertEquals("1 2", text)
        apply(h.undo()!!)
        assertEquals("one 2", text)
        assertEquals("one 2", text)
        apply(h.undo()!!) // " 2"
        apply(h.undo()!!) // "one"
        assertEquals("", text)
        assertFalse(h.canUndo)
        apply(h.redo()!!)
        assertEquals("one", text)
    }
}

class NamesTest {
    @Test fun names() {
        assertEquals("a-b-c", Names.clean(" a/b:c. "))
        assertNull(Names.clean(" .. "))
        val taken = setOf("x/a.md", "x/a (2).md")
        assertEquals("x/a (3).md", Names.free("x/a.md") { it in taken })
        val copy = Names.conflict("x/a.md", "2026-12-27")
        assertEquals("x/a (conflict 2026-12-27).md", copy)
        for (name in listOf(copy, "x/a (conflicted copy 2026-12-27 101010).md", "x/a_conflict-20261227-101010.md", "x/a.sync-conflict-20261227-101010-ABC.md")) {
            assertTrue(name, Names.isConflict(name))
            assertEquals(name, "x/a.md", Names.original(name))
        }
        assertFalse(Names.isConflict("Conflict resolution (draft).md"))
    }

    @Test fun picturesGoToTheNearestResourcesFolder() {
        val folders = setOf("resources", "a/b", "a/resources", "c")
        assertEquals("a/resources", Links.resources("a/b", folders))
        assertEquals("resources", Links.resources("c", folders))
        assertEquals("c/resources", Links.resources("c", setOf("a/resources")))
        assertEquals("../resources/a%20b%28.png", Links.relative("a/b", "a/resources/a b(.png"))
        assertEquals("resources/p.png", Links.relative("", "resources/p.png"))
    }

    @Test fun aMovedNoteStillLeadsToItsFiles() {
        val files = setOf("resources/a b.png", "a/note.md", "a/other.md")
        val text = "![x](../resources/a%20b.png) [o](other.md#top \"t\") [w](https://x.org) [gone](no.md)\r\n```\n[o](other.md)\n```\n"
        assertEquals(
            "![x](../../resources/a%20b.png) [o](../other.md#top \"t\") [w](https://x.org) [gone](no.md)\r\n```\n[o](other.md)\n```\n",
            Links.rebase(text, "a", "a/sub", files),
        )
        assertEquals(text, Links.rebase(text, "a", "a", files))
    }

    @Test fun thePinSetLastWins() {
        val here = Pins()
        here.set("Notes", "a.md", true, 10)
        val there = Pins(here.toJson())
        there.set("Notes", "a.md", false, 5) // a clock behind: still after what it changed
        here.set("Notes", "b.md", true, 20)
        here.merge(there)
        assertEquals(setOf("b.md"), here.pinned("Notes"))
        here.move("Notes", "b.md", "c.md", 30)
        assertEquals(setOf("c.md"), here.pinned("Notes"))
        assertTrue(here.same(Pins(here.toJson())))
        assertTrue(Pins("not json").pinned("Notes").isEmpty())
    }
}

class VersionsTest {
    @get:Rule val temp = TemporaryFolder()
    private var time = 100L * 86_400_000

    @Test fun tenVersionsForThirtyDays() {
        val versions = Versions(temp.newFolder(), { 10 }, { 30 }, { time })
        for (i in 1..12) versions.keep("a.md", "v$i".toByteArray())
        assertEquals(10, versions.list("a.md").size)
        assertEquals("v12", versions.list("a.md").first().file.readText())
        versions.keep("a.md", "v12".toByteArray())
        assertEquals(10, versions.list("a.md").size)
        time += 31L * 86_400_000
        versions.keep("a.md", "new".toByteArray())
        assertEquals(listOf("new"), versions.list("a.md").map { it.file.readText() })
        versions.rename("a.md", "b.md")
        assertEquals(1, versions.list("b.md").size)
        assertTrue(versions.list("a.md").isEmpty())
    }
}

/** The data-safety rules of design section 6, on the phone's side of them. */
class SafetyTest {
    @get:Rule val temp = TemporaryFolder()

    /** The server's notes folder, with a version number for each file. It cannot delete. */
    private class Server : NotesServer {
        val files = LinkedHashMap<String, String>()
        private val versions = HashMap<String, Int>()
        val folders = HashSet<String>()
        val trash = LinkedHashMap<String, String>()
        val changes = ArrayList<String>()
        var down = false
        /** Takes what is put, but its answer is lost. */
        var mute = false
        /** The file it does not take. */
        var refuse: String? = null

        fun change(path: String, text: String) {
            files[path] = text
            versions[path] = (versions[path] ?: 0) + 1
        }

        fun tag(path: String) = "t${versions[path]}"

        override fun list(folder: String): List<Remote> {
            if (down) throw IOException("offline")
            val prefix = if (folder.isEmpty()) "" else "$folder/"
            val names = (files.keys + folders.map { "$it/" }).filter { it.startsWith(prefix) && it != prefix }
                .groupBy { it.removePrefix(prefix).substringBefore('/') }
            return names.map { (name, below) ->
                val path = prefix + name
                val isFolder = below.any { it != path }
                Remote(name, if (isFolder) below.joinToString { "$it ${versions[it]}" }.hashCode().toString() else tag(path), isFolder, 1000)
            }
        }

        override fun get(path: String): ByteArray {
            if (down) throw IOException("offline")
            return files.getValue(path).toByteArray()
        }

        override fun put(path: String, data: ByteArray, tag: String?): String {
            if (down || path == refuse) throw IOException("offline")
            if (if (tag == null) path in files else path !in files || tag != tag(path)) throw Changed()
            changes.add("put $path")
            change(path, String(data))
            if (mute) throw IOException("timeout")
            return tag(path)
        }

        override fun move(from: String, to: String) {
            if (to in files || to in folders || files.keys.any { it.startsWith("$to/") }) throw Changed()
            changes.add("move $from $to")
            if (from !in files) {
                folders.filter { Paths.within(it, from) }.forEach {
                    folders.remove(it)
                    folders.add(Paths.rehome(it, from, to))
                }
                files.keys.filter { Paths.within(it, from) }.forEach {
                    versions[Paths.rehome(it, from, to)] = versions.getValue(it)
                    files[Paths.rehome(it, from, to)] = files.remove(it)!!
                }
                return
            }
            versions[to] = versions.getValue(from)
            files[to] = files.remove(from)!!
        }

        override fun mkdir(folder: String) {
            folders.add(folder)
        }

        override fun trash(path: String) {
            changes.add("trash $path")
            folders.removeAll { Paths.within(it, path) }
            files.keys.filter { Paths.within(it, path) }.forEach { trash[it] = files.remove(it)!! }
        }
    }

    private class Memory : Mirror {
        val files = HashMap<String, ByteArray>()
        override fun write(path: String, data: ByteArray) {
            files[path] = data
        }
        override fun delete(path: String) {
            files.remove(path)
        }
        override fun exists(path: String) = path in files
        override fun read(path: String) = files[path]
    }

    private val server = Server()
    private val mirror = Memory()
    private val state = SyncState()
    private val journal by lazy { Journal(temp.newFolder("journal")) }
    private val versions by lazy { Versions(temp.newFolder("versions"), { 10 }, { 30 }) }
    private var allow = false

    private fun pull(): SyncResult {
        val stop: (List<String>) -> Int = { gone ->
            val notes = state.items.values.count { !it.isFolder && Paths.isNote(it.path) }
            val going = gone.size + journal.gone().keys.count { Paths.isNote(it) }
            if (!allow && going * 5 > notes) going else 0
        }
        return Sync(server, mirror, state, { true }, {}, stop = stop).run(true)
    }

    private fun sync(): PushResult? {
        if (pull().stopped > 0) return null
        return Push(server, journal, state, mirror, versions, "2026-12-27").run()
    }

    private fun text(path: String) = String(journal.content(path) ?: mirror.files.getValue(path))

    private fun edit(path: String, new: String) =
        journal.edit(path, new.toByteArray(), mirror.files[journal.origin(path)], state.items[journal.origin(path)]?.tag)

    private fun start(vararg files: Pair<String, String>) {
        files.forEach { server.change(it.first, it.second) }
        sync()
    }

    private fun many() = start(*(1..10).map { "n$it.md" to "note $it\n" }.toTypedArray())

    @Test fun aNoteTheUserDidNotEditIsNeverRewritten() {
        start("a.md" to "\uFEFFa\r\n", "b.md" to "b")
        edit("a.md", "\uFEFFa\r\n") // opened and saved as it was
        sync()
        assertTrue(journal.isEmpty)
        assertTrue(server.changes.isEmpty())
        edit("b.md", "B")
        edit("b.md", "b") // edited and put back
        sync()
        assertTrue(server.changes.isEmpty())
    }

    @Test fun anEditIsSentOnlyOverTheVersionItStartedFrom() {
        start("a.md" to "one\ntwo\nthree\n")
        edit("a.md", "ONE\ntwo\nthree\n")
        sync()
        assertEquals("ONE\ntwo\nthree\n", server.files["a.md"])
        assertTrue(journal.isEmpty)
        assertEquals("one\ntwo\nthree\n", versions.list("a.md").single().file.readText())
    }

    @Test fun changesOnOtherLinesAreMerged() {
        start("a.md" to "one\ntwo\nthree\n")
        edit("a.md", "ONE\ntwo\nthree\n")
        server.change("a.md", "one\ntwo\nTHREE\n")
        val result = sync()!!
        assertEquals("ONE\ntwo\nTHREE\n", server.files["a.md"])
        assertEquals("ONE\ntwo\nTHREE\n", text("a.md"))
        assertTrue(result.conflicts.isEmpty())
        assertTrue(journal.isEmpty)
        assertTrue(versions.list("a.md").any { it.file.readText() == "one\ntwo\nTHREE\n" })
    }

    @Test fun changesOfTheSameLineKeepBoth() {
        start("a.md" to "one\n")
        edit("a.md", "mine\n")
        server.change("a.md", "theirs\n")
        val result = sync()!!
        assertEquals("mine\n", server.files["a.md"])
        assertEquals("mine\n", text("a.md"))
        assertEquals("theirs\n", server.files["a (conflict 2026-12-27).md"])
        assertEquals(listOf("a (conflict 2026-12-27).md"), result.conflicts)
        assertTrue(journal.isEmpty)
    }

    /** What the editor does: the next change starts from the text saved last, whatever a sync did meanwhile. */
    private fun type(path: String, from: String, new: String) = journal.edit(path, new.toByteArray(), from.toByteArray(), "")

    @Test fun aChangeSentWithoutAnAnswerIsNotSomeoneElses() {
        start("a.md" to "one\n")
        edit("a.md", "one\n\n")
        server.mute = true
        assertEquals(1, sync()!!.failed)
        server.mute = false
        assertEquals("one\n\n", server.files["a.md"])
        type("a.md", "one\n\n", "one\nabcde\n")
        assertTrue(sync()!!.conflicts.isEmpty())
        assertEquals("one\nabcde\n", server.files["a.md"])
        assertEquals(setOf("a.md"), server.files.keys)
        assertTrue(journal.isEmpty)
    }

    @Test fun aNewNoteSentWithoutAnAnswerIsNotSomeoneElses() {
        start("x.md" to "x")
        journal.create("a.md", "one\n".toByteArray())
        server.mute = true
        sync()
        server.mute = false
        type("a.md", "one\n", "one two\n")
        assertTrue(sync()!!.conflicts.isEmpty())
        assertEquals("one two\n", server.files["a.md"])
        assertEquals(setOf("x.md", "a.md"), server.files.keys)
    }

    @Test fun aMergeSentWithoutAnAnswerKeepsTheChangesOfBoth() {
        start("a.md" to "one\ntwo\nthree\n")
        edit("a.md", "ONE\ntwo\nthree\n")
        server.change("a.md", "one\ntwo\nTHREE\n")
        server.mute = true
        sync()
        server.mute = false
        assertEquals("ONE\ntwo\nTHREE\n", server.files["a.md"])
        type("a.md", "ONE\ntwo\nthree\n", "ONE more\ntwo\nthree\n")
        assertTrue(sync()!!.conflicts.isEmpty())
        assertEquals("ONE more\ntwo\nTHREE\n", server.files["a.md"])
    }

    @Test fun whatWasSentWithoutAnAnswerIsRememberedAfterARestartAndARename() {
        start("a.md" to "one\n")
        edit("a.md", "one\n\n")
        server.mute = true
        sync()
        server.mute = false
        type("a.md", "one\n\n", "one\nabcde\n")
        journal.move("a.md", "b.md")
        val again = Journal(temp.root.resolve("journal"))
        pull()
        val result = Push(server, again, state, mirror, versions, "2026-12-27").run()
        assertTrue(result.conflicts.isEmpty())
        assertEquals(mapOf("b.md" to "one\nabcde\n"), server.files.toMap())
    }

    @Test fun someoneElsesChangeAfterOneSentWithoutAnAnswerIsStillAConflict() {
        start("a.md" to "one\n")
        edit("a.md", "mine\n")
        server.mute = true
        sync()
        server.mute = false
        server.change("a.md", "theirs\n")
        type("a.md", "mine\n", "mine too\n")
        assertEquals(1, sync()!!.conflicts.size)
        assertEquals(setOf("mine too\n", "theirs\n"), server.files.values.toSet())
    }

    @Test fun typingOnAfterAConflictMakesNoOtherCopy() {
        start("a.md" to "one\n")
        edit("a.md", "mine\n")
        server.change("a.md", "theirs\n")
        sync()
        type("a.md", "mine\n", "mine, longer\n")
        assertTrue(sync()!!.conflicts.isEmpty())
        type("a.md", "mine, longer\n", "mine, longer still\n")
        assertTrue(sync()!!.conflicts.isEmpty())
        assertEquals(mapOf("a.md" to "mine, longer still\n", "a (conflict 2026-12-27).md" to "theirs\n"), server.files.toMap())
    }

    @Test fun aConflictHalfSentIsNotCopiedTwice() {
        start("a.md" to "one\n")
        edit("a.md", "mine\n")
        server.change("a.md", "theirs\n")
        server.refuse = "a.md"
        sync()
        server.refuse = null
        sync()
        assertEquals(mapOf("a.md" to "mine\n", "a (conflict 2026-12-27).md" to "theirs\n"), server.files.toMap())
        assertTrue(journal.isEmpty)
    }

    @Test fun aNewFileNeverReplacesOne() {
        start("x.md" to "x")
        journal.create("a.md", "mine".toByteArray())
        server.change("a.md", "theirs")
        sync()
        assertEquals("theirs", server.files["a.md"])
        assertEquals("mine", server.files["a (conflict 2026-12-27).md"])
    }

    @Test fun aChangeMadeWhileOfflineWaits() {
        start("a.md" to "a")
        edit("a.md", "b")
        server.down = true
        runCatching { sync() }
        assertTrue(journal.unsent("a.md"))
        server.down = false
        sync()
        assertEquals("b", server.files["a.md"])
    }

    @Test fun aChangeOutlivesTheApp() {
        start("a.md" to "a")
        edit("a.md", "b")
        journal.create("new.md", "n".toByteArray())
        journal.move("new.md", "renamed.md")
        val again = Journal(temp.root.resolve("journal"))
        assertArrayEquals("b".toByteArray(), again.content("a.md"))
        assertArrayEquals("n".toByteArray(), again.content("renamed.md"))
        assertEquals(2, again.pending)
    }

    @Test fun aDeletionIsAMoveToTheTrash() {
        many()
        journal.delete("n1.md", state.items["n1.md"]!!.tag)
        assertNull(journal.view(state.items)["n1.md"])
        sync()
        assertEquals("note 1\n", server.trash["n1.md"])
        assertFalse("n1.md" in server.files)
        assertTrue(versions.list("n1.md").isNotEmpty())
    }

    @Test fun anEditedNoteGoesToTheTrashWithItsLastText() {
        many()
        edit("n1.md", "last words\n")
        journal.delete("n1.md", state.items["n1.md"]!!.tag)
        sync()
        assertEquals("last words\n", server.trash["n1.md"])
        assertTrue(journal.isEmpty)
    }

    @Test fun aNoteChangedOnTheServerIsNotDeleted() {
        many()
        journal.delete("n1.md", state.items["n1.md"]!!.tag)
        server.change("n1.md", "news\n")
        assertEquals(listOf("n1.md"), sync()!!.kept)
        assertEquals("news\n", server.files["n1.md"])
        assertEquals("news\n", text("n1.md"))
        assertTrue(server.trash.isEmpty())
    }

    @Test fun anEditedNoteDeletedOnTheServerIsPutBack() {
        many()
        edit("n1.md", "still wanted\n")
        server.files.remove("n1.md")
        assertEquals(listOf("n1.md"), sync()!!.restored)
        assertEquals("still wanted\n", server.files["n1.md"])
    }

    @Test fun manyNotesGoneFromTheServerStopTheSync() {
        many()
        edit("n5.md", "changed\n")
        (1..3).forEach { server.files.remove("n$it.md") }
        assertNull(sync())
        assertEquals("note 1\n", text("n1.md"))
        assertEquals("note 5\n", server.files["n5.md"]) // nothing at all is done until the user says
        allow = true
        sync()
        assertFalse("n1.md" in mirror.files)
        assertEquals("changed\n", server.files["n5.md"])
    }

    @Test fun manyDeletionsOnThePhoneStopTheSync() {
        many()
        (1..3).forEach { journal.delete("n$it.md", state.items["n$it.md"]!!.tag) }
        assertNull(sync())
        assertTrue(server.trash.isEmpty())
        allow = true
        sync()
        assertEquals(3, server.trash.size)
    }

    @Test fun twoNotesOfTenDoNotStop() {
        many()
        server.files.remove("n1.md")
        server.files.remove("n2.md")
        assertTrue(sync() != null)
        assertFalse("n1.md" in mirror.files)
    }

    @Test fun renameAndMoveAreMovesOnTheServer() {
        start("a.md" to "a")
        journal.move("a.md", "sub/b.md")
        assertEquals("a", text("a.md"))
        assertTrue(journal.view(state.items).containsKey("sub/b.md"))
        sync()
        assertEquals(listOf("move a.md sub/b.md"), server.changes)
        assertEquals("a", server.files["sub/b.md"])
        assertEquals("a", text("sub/b.md"))
        assertTrue(journal.isEmpty)
    }

    @Test fun aRenamedAndEditedNoteKeepsBoth() {
        start("a.md" to "a\n")
        edit("a.md", "b\n")
        journal.move("a.md", "c.md")
        journal.move("c.md", "d.md")
        sync()
        assertEquals(mapOf("d.md" to "b\n"), server.files)
        assertTrue(journal.isEmpty)
    }

    @Test fun aMoveNeverReplacesAFile() {
        start("a.md" to "a")
        journal.move("a.md", "b.md")
        server.change("b.md", "theirs")
        // The listing that would show b.md is the one made before sending.
        sync()
        assertEquals("theirs", server.files["b.md"])
        assertEquals("a", server.files["b (2).md"])
    }

    @Test fun aNewNoteDeletedBeforeItWasSentLeavesNothing() {
        start("a.md" to "a")
        journal.create("new.md", "n".toByteArray())
        journal.delete("new.md", null)
        assertTrue(journal.isEmpty)
    }

    private fun deleteFolder(folder: String) =
        journal.deleteFolder(folder, journal.view(state.items).values.filter { !it.isFolder && Paths.within(it.path, folder) }
            .associate { it.path to state.items[journal.origin(it.path)]?.tag })

    private fun trip() = start("Trip/a.md" to "a", "Trip/sub/b.md" to "b", "Trip two/c.md" to "c", "d.md" to "d")

    @Test fun aFolderGoesToTheTrashInOneGo() {
        trip()
        allow = true
        deleteFolder("Trip")
        assertEquals(setOf("Trip two", "Trip two/c.md", "d.md"), journal.view(state.items).keys)
        assertEquals("nothing is sent yet", 4, server.files.size)
        assertEquals("kept through a restart", listOf("Trip"), Journal(temp.root.resolve("journal")).goneFolders())
        sync()
        assertEquals(listOf("trash Trip"), server.changes)
        assertEquals(mapOf("Trip/a.md" to "a", "Trip/sub/b.md" to "b"), server.trash)
        assertEquals(setOf("Trip two/c.md", "d.md"), mirror.files.keys)
        assertEquals(1, versions.list("Trip/sub/b.md").size)
        assertTrue(journal.isEmpty)
    }

    @Test fun aFileChangedOrAddedOnTheServerIsKeptWithItsFolder() {
        trip()
        allow = true
        deleteFolder("Trip")
        server.change("Trip/a.md", "newer")
        server.change("Trip/new.md", "new")
        assertEquals(listOf("Trip/a.md"), sync()!!.kept)
        assertEquals(listOf("trash Trip/sub/b.md"), server.changes)
        assertEquals(setOf("Trip/a.md", "Trip/new.md", "Trip two/c.md", "d.md"), server.files.keys)
        assertTrue(journal.isEmpty)
        sync()
        assertTrue(journal.view(state.items).keys.containsAll(listOf("Trip", "Trip/a.md", "Trip/new.md")))
    }

    @Test fun aNoteMovedOutBeforeItsFolderIsDeletedIsKept() {
        trip()
        allow = true
        journal.move("Trip/a.md", "a.md")
        edit("Trip/sub/b.md", "b2")
        deleteFolder("Trip")
        sync()
        assertEquals(setOf("a.md", "Trip two/c.md", "d.md"), server.files.keys)
        assertEquals("its last text goes to the trash", mapOf("Trip/sub/b.md" to "b2"), server.trash)
        assertTrue(journal.isEmpty)
    }

    @Test fun aFolderMadeAgainUnderTheSameNameIsNew() {
        trip()
        allow = true
        deleteFolder("Trip")
        journal.addFolder("Trip")
        journal.create("Trip/z.md", "z".toByteArray())
        assertEquals(setOf("Trip", "Trip/z.md", "Trip two", "Trip two/c.md", "d.md"), journal.view(state.items).keys)
        sync()
        assertEquals(setOf("Trip/z.md", "Trip two/c.md", "d.md"), server.files.keys)
        assertEquals(setOf("Trip/a.md", "Trip/sub/b.md"), server.trash.keys)
        assertTrue(journal.isEmpty)
    }

    // ── a folder renamed or moved ─────────────────────────────────────────

    private fun moveFolder(from: String, to: String) =
        journal.moveFolder(from, to, journal.view(state.items).values.filter { !it.isFolder && Paths.within(it.path, from) }.map { it.path })

    private fun shown() = journal.view(state.items).keys

    /** After a sync, nothing is left to send and the phone shows what the server has. */
    private fun settled(vararg files: Pair<String, String>) {
        sync()
        assertTrue("nothing left to send", journal.isEmpty)
        assertEquals(files.toMap(), server.files.toMap())
        assertEquals(files.toMap(), mirror.files.mapValues { String(it.value) })
        sync()
        assertEquals(files.map { it.first }.toSet(), state.items.values.filter { !it.isFolder }.map { it.path }.toSet())
    }

    @Test fun aFolderIsRenamedInOneGoWithWhatThePhoneDoesNotKnow() {
        trip()
        moveFolder("Trip", "Voyage")
        assertEquals(setOf("Voyage", "Voyage/a.md", "Voyage/sub", "Voyage/sub/b.md", "Trip two", "Trip two/c.md", "d.md"), shown())
        assertEquals("kept through a restart", listOf("Trip" to "Voyage"), Journal(temp.root.resolve("journal")).folderMoves())
        edit("Voyage/a.md", "a2") // changed before it was sent
        server.change("Trip/new.md", "new")
        settled("Voyage/a.md" to "a2", "Voyage/sub/b.md" to "b", "Voyage/new.md" to "new", "Trip two/c.md" to "c", "d.md" to "d")
        assertEquals(listOf("move Trip Voyage", "put Voyage/a.md"), server.changes)
        assertTrue(server.trash.isEmpty())
    }

    @Test fun foldersAreRenamedAndMovedSeveralTimesBeforeASync() {
        trip()
        moveFolder("Trip", "One")
        moveFolder("One/sub", "One/under")
        moveFolder("One", "Trip two/Last")
        journal.move("Trip two/Last/a.md", "a.md")
        assertEquals(setOf("Trip two", "Trip two/c.md", "Trip two/Last", "Trip two/Last/under", "Trip two/Last/under/b.md", "a.md", "d.md"), shown())
        settled("a.md" to "a", "Trip two/Last/under/b.md" to "b", "Trip two/c.md" to "c", "d.md" to "d")
    }

    @Test fun theNameOfARenamedFolderIsFreeAgain() {
        trip()
        moveFolder("Trip", "Old")
        moveFolder("Trip two", "Trip")
        journal.addFolder("Trip two")
        journal.create("Trip two/n.md", "n".toByteArray())
        assertTrue(shown().containsAll(listOf("Old/a.md", "Trip/c.md", "Trip two/n.md")))
        settled("Old/a.md" to "a", "Old/sub/b.md" to "b", "Trip/c.md" to "c", "Trip two/n.md" to "n", "d.md" to "d")
    }

    @Test fun aRenamedFolderCanBeDeletedWholeOrInPart() {
        trip()
        allow = true
        moveFolder("Trip", "Voyage")
        deleteFolder("Voyage/sub")
        assertEquals(setOf("Voyage", "Voyage/a.md", "Trip two", "Trip two/c.md", "d.md"), shown())
        settled("Voyage/a.md" to "a", "Trip two/c.md" to "c", "d.md" to "d")
        assertEquals(mapOf("Trip/sub/b.md" to "b"), server.trash)
        moveFolder("Voyage", "Again")
        deleteFolder("Again")
        assertEquals(setOf("Trip two", "Trip two/c.md", "d.md"), shown())
        settled("Trip two/c.md" to "c", "d.md" to "d")
        assertEquals(setOf("Trip/sub/b.md", "Voyage/a.md"), server.trash.keys)
    }

    @Test fun aNoteDeletedInARenamedFolderIsTheOneThatGoes() {
        trip()
        allow = true
        journal.delete("Trip/a.md", state.items["Trip/a.md"]!!.tag)
        moveFolder("Trip", "Voyage")
        settled("Voyage/sub/b.md" to "b", "Trip two/c.md" to "c", "d.md" to "d")
        assertEquals("a", server.trash.values.single())
    }

    @Test fun aFolderOfThatNameMadeMeanwhileOnTheServerIsNotWrittenOver() {
        trip()
        moveFolder("Trip", "Voyage")
        server.change("Voyage/a.md", "theirs")
        sync()
        sync()
        assertEquals("theirs", server.files["Voyage/a.md"])
        assertEquals("a", server.files["Voyage/a (2).md"])
        assertEquals("b", server.files["Voyage/sub/b.md"])
        assertTrue(server.files.keys.none { it.startsWith("Trip/") })
        assertTrue(journal.isEmpty)
    }

    @Test fun aFolderRenamedBeforeItWasEverSent() {
        start("a.md" to "a")
        journal.addFolder("New/sub")
        journal.create("New/n.md", "n".toByteArray())
        moveFolder("New", "Newer")
        assertEquals(setOf("a.md", "Newer", "Newer/sub", "Newer/n.md"), shown())
        settled("a.md" to "a", "Newer/n.md" to "n")
        assertTrue(server.changes.none { "move" in it })
    }

    @Test fun linksThatLeadOutOfAMovedFolderFollow() {
        val files = setOf("Trip/a.md", "Trip/img/x.png", "resources/y.png", "b.md")
        fun moved(path: String) = if (Paths.within(path, "Trip")) Paths.rehome(path, "Trip", "Old/Trip") else path
        val text = "[a](a.md) ![](img/x.png) ![](../resources/y.png) [b](../Trip/a.md) [web](https://a.b) [gone](no.md)"
        assertEquals(
            "[a](a.md) ![](img/x.png) ![](../../resources/y.png) [b](../Trip/a.md) [web](https://a.b) [gone](no.md)",
            Links.rebase(text, "Trip", "Old/Trip", files, ::moved),
        )
        assertEquals("[b](a.md)", Links.rebase("[b](../Trip/a.md)", "Trip", "T", files) { if (Paths.within(it, "Trip")) Paths.rehome(it, "Trip", "T") else it })
    }

    @Test fun aFolderNeverSentLeavesNothing() {
        start("a.md" to "a")
        journal.addFolder("New/sub")
        journal.create("New/n.md", "n".toByteArray())
        deleteFolder("New")
        assertEquals(setOf("a.md"), journal.view(state.items).keys)
        sync()
        assertEquals(emptyList<String>(), server.changes)
        assertTrue(journal.isEmpty)
    }
}
