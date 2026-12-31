package io.github.vipemee.lilypad.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.TreeMap

class LockedTest {
    @get:Rule val temp = TemporaryFolder()

    /** The notes folder of a server, as bytes. A request can be made to fail. */
    private class Server : NotesServer {
        val files = TreeMap<String, ByteArray>()
        val folders = HashSet<String>()
        val trash = LinkedHashMap<String, ByteArray>()
        private val versions = HashMap<String, Int>()
        private var clock = 0
        var fail: (String) -> IOException? = { null }
        var asked = 0

        private fun ask(what: String) {
            asked++
            fail(what)?.let { throw it }
        }

        fun set(path: String, data: ByteArray) {
            var at = Paths.parent(path)
            while (at.isNotEmpty()) {
                folders.add(at)
                at = Paths.parent(at)
            }
            files[path] = data
            versions[path] = ++clock
        }

        fun set(path: String, text: String) = set(path, text.toByteArray())
        private fun tag(path: String) = "t${versions[path]}"

        override fun list(folder: String): List<Remote> {
            ask("list $folder")
            return (files.keys + folders).filter { Paths.parent(it) == folder && it != folder }.map { path ->
                val below = files.keys.filter { Paths.within(it, path) }
                Remote(Paths.name(path), if (path in files) tag(path) else (below.map { it + versions[it] } + folders.filter { Paths.within(it, path) }).hashCode().toString(), path !in files, 1)
            }
        }

        override fun get(path: String): ByteArray {
            ask("get $path")
            return files[path] ?: throw IOException("not found")
        }

        override fun put(path: String, data: ByteArray, tag: String?): String {
            ask("put $path")
            if (Paths.parent(path).let { it.isNotEmpty() && it !in folders }) throw IOException("no such folder")
            if (if (tag == null) path in files else path !in files || tag != tag(path)) throw Changed()
            set(path, data)
            return tag(path)
        }

        override fun move(from: String, to: String) {
            ask("move $from $to")
            if (to in files || to in folders) throw Changed()
            files.keys.filter { Paths.within(it, from) }.forEach { f ->
                files[Paths.rehome(f, from, to)] = files.remove(f)!!
                versions[Paths.rehome(f, from, to)] = versions.getValue(f)
            }
            folders.filter { Paths.within(it, from) }.forEach {
                folders.remove(it)
                folders.add(Paths.rehome(it, from, to))
            }
        }

        override fun mkdir(folder: String) {
            ask("mkdir $folder")
            folders.add(folder)
        }

        override fun trash(path: String) {
            ask("trash $path")
            files.keys.filter { Paths.within(it, path) }.forEach { trash[it] = files.remove(it)!! }
            folders.removeAll { Paths.within(it, path) }
        }

        /** Nothing that can be read of what is in [folder]. */
        fun assertSealed(folder: String, vararg words: String) {
            for ((path, data) in files) if (Paths.within(path, folder) && !path.endsWith(Marker.NAME)) {
                assertTrue(path, path.removePrefix("$folder/").split('/').all { it.endsWith(".lilypad") })
                for (w in words) assertFalse("$path shows $w", w in String(data, Charsets.ISO_8859_1) || w in path)
            }
        }
    }

    private class Memory : Mirror {
        val files = TreeMap<String, ByteArray>()
        override fun write(path: String, data: ByteArray) { files[path] = data }
        override fun delete(path: String) { files.remove(path) }
        override fun exists(path: String) = path in files
        override fun read(path: String) = files[path]
    }

    private inner class Phone(val server: Server) {
        var saved: String? = null
        val book = LockBook(null) { saved = it }
        val mirror = Memory()
        val state = SyncState()
        val journal = Journal(temp.newFolder())
        val versions = Versions(temp.newFolder(), { 10 }, { 30 })
        var writable = true
        val gone = ArrayList<String>()

        fun notes(book: LockBook = this.book) = LockedNotes(server, "Notes", book, { writable })

        fun sync(book: LockBook = this.book): PushResult {
            val notes = notes(book)
            for (f in book.unlocking("Notes")) if (!notes.unlock(f)) book.lock("Notes/$f")
            Sync(notes, mirror, state, { true }, {}, stop = { gone.addAll(it); 0 }).run(book.unsettled("Notes"))
            return if (writable) Push(notes, journal, state, mirror, versions, "2026-12-29").run() else PushResult()
        }

        fun shown() = mirror.files.mapValues { String(it.value) }.toMap()
        fun edit(path: String, text: String) = journal.edit(path, text.toByteArray(), mirror.files[path], state.items[path]?.tag)
    }

    private val server = Server()
    private val plain = mapOf("Private/diary.md" to "dear diary", "Private/sub/deep/été.md" to "summer", "open.md" to "for all", "Work/plan.md" to "the plan")

    private fun phone(): Phone {
        plain.forEach { (path, text) -> server.set(path, text) }
        return Phone(server).apply { sync() }
    }

    private fun locked(): Phone = phone().apply {
        book.lock("Notes/Private")
        sync()
    }

    // ── format ───────────────────────────────────────────────────────────

    /** LilyPad Notes Desktop has the same file in its tests. */
    @Test fun theVectorsAreRead() {
        val v = JSONObject(File("src/test/resources/bridge/vectors.json").readText())
        fun bytes(o: JSONObject, name: String) = B64u.decode(o.getString(name))!!
        val master = bytes(v, "master")
        assertEquals(v.getString("recovery"), RecoveryKey.show(master))
        assertArrayEquals(master, RecoveryKey.read(v.getString("recovery")))
        val key = FolderKey.of(master, bytes(v, "salt"))
        assertArrayEquals(bytes(v, "folderKey"), key.key)
        assertEquals(v.getString("id"), key.id)
        assertEquals(v.getString("unlocked"), key.unlocked)
        val names = v.getJSONObject("names")
        names.keys().forEach { name ->
            assertEquals(names.getString(name), key.sealName(name))
            assertEquals(name, key.openName(names.getString(name)))
        }
        val file = v.getJSONObject("file")
        assertEquals(file.getString("text"), String(key.open(bytes(file, "sealed"))))
        val pc = v.getJSONObject("computer")
        val computer = Computer.parse(pc.getString("link"), 5)!!
        assertEquals(pc.getString("code"), computer.code)
        assertEquals("Office PC", computer.name)
        // Read by the tests of LilyPad Notes Desktop, which has its own copy (docs/LOCKED.md); made again when LILYPAD_VECTORS says so, as it holds random parts.
        if (System.getenv("LILYPAD_VECTORS") == "write") {
            val says = JSONObject().put("notes", "Notes").put("folders", JSONObject().put("Private", JSONObject().put("id", key.id).put("key", B64u.encode(key.key))))
            File("src/test/resources/bridge/phone.json").writeBytes(computer.seal(says.toString()))
        }
    }

    @Test fun namesAndContentsAreAuthenticated() {
        val key = FolderKey.of(ByteArray(32) { 1 }, FolderKey.salt(1))
        val other = FolderKey.of(ByteArray(32) { 2 }, key.salt)
        val sealed = key.sealName("secret plan.md")
        assertNull(other.openName(sealed))
        assertNull(key.openName("secret plan.md"))
        assertNull(key.openName(".lilypad"))
        val swapped = (if (sealed[30] == 'A') 'B' else 'A').let { sealed.replaceRange(30, 31, it.toString()) }
        assertNull(key.openName(swapped))
        assertEquals("é".repeat(84) + "x", key.openName(key.sealName("é".repeat(84) + "x")))
        assertTrue(key.sealName("n".repeat(169)).length <= 255)
        assertThrows { key.sealName("n".repeat(170)) }

        val data = key.seal("hello".toByteArray())
        assertNotEquals(data.toList(), key.seal("hello".toByteArray()).toList())
        assertEquals("hello", String(key.open(data)))
        assertEquals(0, key.open(key.seal(ByteArray(0))).size)
        for (i in data.indices) assertThrows { key.open(data.copyOf().also { it[i] = (it[i] + 1).toByte() }) }
        assertThrows { other.open(data) }
        assertThrows { key.open("# A readable note that is long enough to be one".toByteArray()) }
    }

    private fun assertThrows(work: () -> Unit) {
        val thrown = runCatching(work).exceptionOrNull()
        assertTrue("$thrown", thrown is IOException)
    }

    @Test fun aRecoveryKeyIsReadHoweverItIsTyped() {
        repeat(50) { n ->
            val master = ByteArray(32) { (it * n + n).toByte() }
            val shown = RecoveryKey.show(master)
            assertArrayEquals(master, RecoveryKey.read(shown))
            assertArrayEquals(master, RecoveryKey.read(shown.lowercase().replace(" ", "-").replace('0', 'o').replace('1', 'l')))
            val wrong = shown.replaceRange(7, 8, if (shown[7] == 'A') "B" else "A")
            assertNull(RecoveryKey.read(wrong))
            assertNull(RecoveryKey.read(shown.dropLast(1)))
        }
        assertNull(RecoveryKey.read(""))
    }

    // ── locking ──────────────────────────────────────────────────────────

    @Test fun lockingHidesAFolderAndThePhoneStillReadsIt() {
        val phone = locked()
        assertEquals(plain, phone.shown())
        server.assertSealed("Private", "diary", "summer", "deep")
        assertEquals("for all", String(server.files.getValue("open.md")))
        assertEquals("the readable ones are in the trash", setOf("Private/diary.md", "Private/sub/deep/été.md"), server.trash.keys)
        assertEquals("nothing looked deleted", emptyList<String>(), phone.gone)
        assertFalse(phone.book.unsettled("Notes"))

        // Then it is a folder like another.
        phone.edit("Private/diary.md", "dear diary, again")
        phone.journal.create("Private/new/x.md", "fresh words".toByteArray())
        phone.journal.move("Private/sub/deep/été.md", "Private/winter.md")
        val result = phone.sync()
        assertEquals(0, result.failed)
        phone.sync()
        assertEquals(setOf("Private/diary.md", "Private/new/x.md", "Private/winter.md", "open.md", "Work/plan.md"), phone.shown().keys)
        server.assertSealed("Private", "diary", "summer", "fresh", "winter")
        assertEquals("a second look asks no more than the top", 1, server.run { asked = 0; phone.sync(); asked })

        // As kept on the phone.
        val again = LockBook(phone.saved, {})
        assertEquals("dear diary, again", String(phone.notes(again).get("Private/diary.md")))
        assertFalse("the keys are not on the server", server.files.values.any { "master" in String(it) })
    }

    /** Whatever breaks, at whatever moment: nothing is lost, and it ends locked. */
    @Test fun lockingAndUnlockingSurviveAnyInterruption() {
        for (unlock in listOf(false, true)) {
            var at = 0
            while (true) {
                val server = Server()
                plain.forEach { (path, text) -> server.set(path, text) }
                val phone = Phone(server).apply { sync() }
                phone.book.lock("Notes/Private")
                if (unlock) {
                    phone.sync()
                    phone.book.unlock("Notes/Private")
                }
                var n = 0
                var hit = false
                server.fail = { if (n++ == at) IOException("offline").also { hit = true } else null }
                runCatching { phone.sync() }
                server.fail = { null }
                repeat(2) { phone.sync() }
                assertEquals("cut at $at", plain, phone.shown())
                if (unlock) {
                    assertEquals("for the server", "dear diary", server.files["Private/diary.md"]?.let { String(it) })
                    assertTrue(server.files.keys.none { it.endsWith(".lilypad") })
                    assertNull(phone.book.key("Notes/Private"))
                } else {
                    server.assertSealed("Private", "diary", "summer")
                    assertEquals(3, server.files.keys.count { Paths.within(it, "Private") })
                }
                if (!hit) break
                at++
            }
            assertTrue("$at", at > 10)
        }
    }

    @Test fun whatAComputerPutsThereIsEncryptedToo() {
        val phone = locked()
        server.set("Private/from pc.md", "typed on the computer")
        server.set("Private/box/in.md", "boxed")
        server.set("Private/.obsidian/app.json", "{}")
        server.set("Private/diary.md", "another diary")
        phone.sync()
        assertEquals("typed on the computer", phone.shown()["Private/from pc.md"])
        assertEquals("boxed", phone.shown()["Private/box/in.md"])
        assertEquals("dear diary", phone.shown()["Private/diary.md"])
        assertEquals("another diary", phone.shown()["Private/diary (2).md"])
        assertNotNull(server.files.remove("Private/.obsidian/app.json"))
        server.assertSealed("Private", "typed", "boxed", "diary")
    }

    @Test fun tooLargeOrTooLongStaysReadableAndIsCounted() {
        val phone = phone()
        server.set("Private/film.mp4", "big")
        server.set("Private/${"n".repeat(180)}.md", "long name")
        phone.book.lock("Notes/Private")
        server.fail = { if (it == "get Private/film.mp4") TooLarge() else null }
        val notes = phone.notes()
        assertEquals(setOf("diary.md", "sub"), notes.list("Private").map { it.name }.toSet())
        assertEquals(2, notes.leftReadable)
        assertTrue("Private/film.mp4" in server.files)
        phone.journal.create("Private/${"m".repeat(180)}.md", "x".toByteArray())
        phone.journal.create("Private/ok.md", "x".toByteArray())
        assertEquals(1, phone.sync().failed)
        assertTrue(server.files.keys.none { "mmm" in it })
        assertNotNull(server.files.keys.firstOrNull { it.endsWith(phone.book.key("Notes/Private")!!.sealName("ok.md")) })
    }

    /** What the server shows never makes the phone write in plain text. */
    @Test fun theServerCannotUnlock() {
        val phone = locked()
        val marker = server.files.getValue("Private/${Marker.NAME}")
        val lies = listOf(
            null, "garbage".toByteArray(),
            JSONObject(String(marker)).put("unlocked", "yes").toString().toByteArray(),
            JSONObject(String(marker)).put("v", 2).toString().toByteArray(),
        )
        lies.forEachIndexed { i, lie ->
            if (lie == null) server.files.remove("Private/${Marker.NAME}") else server.set("Private/${Marker.NAME}", lie)
            phone.journal.create("Private/n$i.md", "not for you".toByteArray())
            phone.sync()
            server.assertSealed("Private", "not for you")
            assertNotNull(phone.book.key("Notes/Private"))
            assertEquals(phone.book.key("Notes/Private")!!.id, Marker.parse(server.files.getValue("Private/${Marker.NAME}"))!!.id)
        }

        // The word that ended an earlier locking does not end this one.
        phone.book.unlock("Notes/Private")
        phone.sync()
        val old = server.files.getValue("Private/${Marker.NAME}")
        assertNotNull(Marker.parse(old)!!.unlocked)
        phone.book.lock("Notes/Private")
        phone.sync()
        server.set("Private/${Marker.NAME}", old)
        phone.sync()
        assertNotNull(phone.book.key("Notes/Private"))
        server.assertSealed("Private", "diary")
        // A folder that went, and one of the same name put in its place.
        server.trash("Private")
        server.set("Private/bait.md", "bait")
        phone.sync()
        phone.journal.create("Private/again.md", "still secret".toByteArray())
        phone.sync()
        server.assertSealed("Private", "still secret", "bait")
    }

    // ── moving ───────────────────────────────────────────────────────────

    @Test fun whatMovesInOrOutIsEncryptedOrNot() {
        val phone = locked()
        server.trash.clear()
        phone.journal.move("open.md", "Private/open.md")
        phone.edit("Private/open.md".let { "open.md" }.let { "Private/diary.md" }, "edited")
        phone.journal.move("Private/diary.md", "diary.md")
        assertEquals(0, phone.sync().failed)
        server.assertSealed("Private", "for all")
        assertEquals("edited", String(server.files.getValue("diary.md")))
        assertEquals(0, phone.sync().failed)
        assertEquals(setOf("Private/open.md", "Private/sub/deep/été.md", "diary.md", "Work/plan.md"), phone.shown().keys)
        assertEquals("the encrypted one went to the trash as it was", 1, server.trash.keys.count { it.endsWith(".lilypad") })

        // A whole folder.
        phone.journal.moveFolder("Work", "Private/Work", listOf("Work/plan.md"))
        phone.sync()
        phone.sync()
        assertEquals("the plan", phone.shown()["Private/Work/plan.md"])
        server.assertSealed("Private", "plan", "Work")
        assertTrue(server.folders.none { it == "Work" })
        phone.journal.moveFolder("Private/sub", "sub", listOf("Private/sub/deep/été.md"))
        phone.sync()
        phone.sync()
        assertEquals("summer", String(server.files.getValue("sub/deep/été.md")))
        assertEquals("", phone.gone.joinToString())
    }

    @Test fun aLockedFolderStaysLockedUnderAnotherName() {
        val phone = locked()
        fun rename(from: String, to: String) {
            phone.book.copy("Notes/$from", "Notes/$to")
            phone.journal.moveFolder(from, to, phone.shown().keys.filter { Paths.within(it, from) })
        }
        rename("Private", "Secret")
        assertEquals(0, phone.sync().failed)
        assertEquals(setOf("Secret"), phone.book.locked("Notes"))
        phone.sync()
        assertEquals("dear diary", phone.shown()["Secret/diary.md"])
        server.assertSealed("Secret", "diary")

        // One of that name came meanwhile: nothing goes there in plain text all the same.
        rename("Secret", "Hidden")
        server.set("Hidden/other.md", "other")
        phone.sync()
        phone.sync()
        phone.sync()
        assertEquals(setOf("Hidden/diary.md", "Hidden/sub/deep/été.md", "Hidden/other.md"), phone.shown().keys.filter { Paths.within(it, "Hidden") }.toSet())
        server.assertSealed("Hidden", "diary", "other")

        // Renamed on a computer.
        server.move("Hidden", "Elsewhere")
        phone.sync()
        assertEquals("dear diary", phone.shown()["Elsewhere/diary.md"])
        assertNotNull(phone.book.key("Notes/Elsewhere"))
    }

    // ── the other phone ──────────────────────────────────────────────────

    @Test fun anotherPhoneNeedsTheKey() {
        val phone = phone()
        val other = Phone(server).apply { sync() }
        phone.book.lock("Notes/Private")
        phone.sync()
        other.edit("Private/diary.md", "from the other phone")
        other.journal.create("Private/more.md", "more".toByteArray())
        other.journal.create("Work/w.md", "w".toByteArray())
        val result = other.sync()
        assertEquals(2, result.failed)
        assertTrue("the others go", "Work/w.md" in server.files)
        assertEquals(setOf("Private"), other.book.foreign("Notes"))
        server.assertSealed("Private", "other phone", "more")

        val markers = listOf(Marker.parse(server.files.getValue("Private/${Marker.NAME}"))!!)
        assertFalse(other.book.recover(ByteArray(32), markers))
        assertTrue(other.book.recover(RecoveryKey.read(phone.book.recoveryKeys().single())!!, markers))
        repeat(2) {
            other.state.items.remove("Private")
            other.sync()
        }
        phone.sync()
        assertEquals("from the other phone", phone.shown()["Private/diary.md"])
        assertEquals("more", phone.shown()["Private/more.md"])
        assertEquals(phone.shown(), other.shown())

        // Unlocked, then locked again with a new key: the other one follows.
        phone.book.unlock("Notes/Private")
        phone.sync()
        other.sync()
        assertNull(other.book.key("Notes/Private"))
        assertEquals(phone.shown(), other.shown())
        other.book.lock("Notes/Private")
        other.sync()
        phone.sync()
        assertEquals(other.book.key("Notes/Private")!!.id, phone.book.key("Notes/Private")!!.id)
        assertEquals(other.shown(), phone.shown())
        server.assertSealed("Private", "diary", "more")
    }

    @Test fun aReadOnlyPhoneChangesNothing() {
        val phone = locked()
        server.set("Private/stray.md", "stray")
        phone.writable = false
        val before = server.files.keys.toSet()
        phone.sync()
        assertEquals("stray", phone.shown()["Private/stray.md"])
        assertEquals("dear diary", phone.shown()["Private/diary.md"])
        assertEquals(before, server.files.keys.toSet())
    }

    @Test fun computersAreToldAndForgotten() {
        val phone = phone()
        val link = JSONObject(File("src/test/resources/bridge/vectors.json").readText()).getJSONObject("computer").getString("link")
        assertNull(Computer.parse(link.replace("v=1", "v=2"), 0))
        assertNull(Computer.parse(link.replaceRange(80, 84, "AAAA"), 0))
        val computer = Computer.parse(link, 0)!!
        phone.book.lock("Notes/Private")
        assertFalse(phone.book.untold)
        phone.book.pair(computer)
        assertTrue(phone.book.untold)
        val version = phone.book.version
        assertEquals(setOf(computer.id), phone.book.messages("Notes").keys)
        phone.book.lock("Notes/Work")
        phone.book.told(setOf(computer.id), version)
        assertTrue("changed meanwhile", phone.book.untold)
        phone.book.told(setOf(computer.id), phone.book.version)
        assertFalse(LockBook(phone.saved, {}).untold)
        phone.book.unpair(computer.id)
        assertEquals(emptyList<Computer>(), phone.book.computers)
        assertEquals(setOf(computer.id), phone.book.messages("Notes").keys)
        phone.book.told(setOf(computer.id), phone.book.version)
        assertTrue(phone.book.messages("Notes").isEmpty())
    }
}
