package io.github.vipemee.lilypad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareTest {
    @get:Rule val temp = TemporaryFolder()

    private class Folder : ShareRemote {
        val files = LinkedHashMap<String, ByteArray>()
        private val tags = HashMap<String, Int>()
        private var version = 0
        val asked = ArrayList<String>()
        /** Requests answered with a failure. */
        var trouble: (String) -> Boolean = { false }

        private fun answer(request: String) {
            asked.add(request)
            if (trouble(request)) throw java.io.IOException("x: HTTP 429")
        }

        // As Nextcloud, a folder's tag changes with anything below it.
        override fun list(folder: String): List<Pair<String, String>> {
            answer("list $folder")
            return files.keys.filter { it.startsWith("$folder/") }.map { it.removePrefix("$folder/").substringBefore('/') }.distinct()
                .map { name -> name to files.keys.filter { it == "$folder/$name" || it.startsWith("$folder/$name/") }.maxOf { tags.getValue(it) }.toString() }
        }
        override fun get(path: String): ByteArray {
            answer("get $path")
            return files.getValue(path)
        }
        override fun put(path: String, data: ByteArray) {
            answer("put $path")
            files[path] = data
            tags[path] = ++version
        }
        override fun mkdir(folder: String) = Unit
    }

    private class Keys : ShareKeys {
        val all = HashMap<Long, ByteArray>().apply { put(1, ByteArray(32) { 1 }) }
        override var epoch = 1L
        override fun key(epoch: Long) = all[epoch]
    }

    private val group = Folder()
    private val keys = Keys()
    private val members = HashSet<String>()

    private inner class Phone(val id: String, val owner: Boolean = false, val keys: Keys = this@ShareTest.keys) : ShareLocal {
        val disk = LinkedHashMap<String, String>()
        val memory = ShareMemory()
        private val bases = temp.newFolder(id)

        init {
            members.add(id)
        }

        override fun files() = disk.keys.toSet()
        override fun read(path: String) = disk[path]?.toByteArray(Charsets.ISO_8859_1)
        override fun write(path: String, data: ByteArray) {
            disk[path] = String(data, Charsets.ISO_8859_1)
        }
        override fun delete(path: String) {
            disk.remove(path)
        }

        fun sync(allow: Boolean = false): ShareResult {
            // Through the app's storage and back, as between two runs.
            val kept = ShareMemory.fromJson(memory.toJson())
            val run = ShareSync("g", id, members, group, this, kept, keys, bases, owner, 20, allow, full = false)
            try {
                run.run()
                run.prune()
            } catch (e: java.io.IOException) {
                // What was done is kept, as the app does.
            }
            memory.files.clear(); memory.files.putAll(kept.files)
            memory.written.clear(); memory.written.putAll(kept.written)
            memory.seen.clear(); memory.seen.putAll(kept.seen)
            return run.result
        }
    }

    private fun pair(vararg files: Pair<String, String>): Pair<Phone, Phone> {
        val a = Phone("a", owner = true)
        val b = Phone("b")
        files.forEach { a.disk[it.first] = it.second }
        a.sync()
        b.sync()
        return a to b
    }

    private fun settle(vararg phones: Phone) = repeat(4) { phones.forEach { it.sync() } }

    private val many = (1..10).map { "n$it.md" to "note $it\n" }.toTypedArray()

    @Test fun filesReachTheOtherAndNothingIsReadableOnTheWay() {
        val (a, b) = pair("trip.md" to "secret plan\n", "resources/p.png" to "\u0089PNG\u0000bytes")
        assertEquals(a.disk, b.disk)
        assertTrue(group.files.values.none { "secret" in String(it) || "bytes" in String(it) })
        assertTrue(group.files.keys.all { it.startsWith("objects/") || it.startsWith("blobs/") })
        assertTrue(group.files.keys.none { "trip" in it })
        // Each phone writes only its own files.
        assertTrue(group.files.keys.filter { it.startsWith("objects/") }.all { it.endsWith("/a.bin") || it.endsWith("/b.bin") })
        val before = group.files.mapValues { it.value.toList() }
        settle(a, b)
        assertEquals("nothing new, nothing written", before, group.files.mapValues { it.value.toList() })
    }

    @Test fun changesTravelBothWaysAndDifferentLinesAreMerged() {
        val (a, b) = pair("n.md" to "one\ntwo\nthree\n")
        b.disk["n.md"] = "one\ntwo\nthree\nfour\n"
        settle(a, b)
        assertEquals("one\ntwo\nthree\nfour\n", a.disk["n.md"])
        a.disk["n.md"] = "ONE\ntwo\nthree\nfour\n"
        b.disk["n.md"] = "one\ntwo\nthree\nFOUR\n"
        settle(a, b)
        assertEquals("ONE\ntwo\nthree\nFOUR\n", a.disk["n.md"])
        assertEquals(a.disk, b.disk)
    }

    @Test fun theSameLineChangedTwiceKeepsBothAlikeOnEveryPhone() {
        val (a, b) = pair("n.md" to "one\n")
        val c = Phone("c")
        c.sync()
        a.disk["n.md"] = "mine\n"
        b.disk["n.md"] = "theirs\n"
        settle(a, b, c)
        assertEquals(a.disk, b.disk)
        assertEquals(a.disk, c.disk)
        assertEquals(2, a.disk.size)
        assertEquals(setOf("mine\n", "theirs\n"), a.disk.values.toSet())
        assertTrue(a.disk.keys.any { Names.isConflict(it) })
    }

    @Test fun aChangeThatIsUndoneStaysUndone() {
        val (a, b) = pair("n.md" to "one\n")
        val c = Phone("c")
        c.sync()
        b.disk["n.md"] = "two\n"
        b.sync()
        a.sync()
        a.disk["n.md"] = "one\n"
        settle(a, b, c)
        assertEquals(mapOf("n.md" to "one\n"), a.disk)
        assertEquals(a.disk, b.disk)
        assertEquals(a.disk, c.disk)
    }

    @Test fun aDeletionTravelsAndAChangeBeatsIt() {
        val (a, b) = pair(*many)
        a.disk.remove("n1.md")
        settle(a, b)
        assertFalse("n1.md" in b.disk)
        a.disk.remove("n2.md")
        b.disk["n2.md"] = "still wanted\n"
        settle(a, b)
        assertEquals("still wanted\n", a.disk["n2.md"])
        assertEquals("still wanted\n", b.disk["n2.md"])
    }

    @Test fun manyDeletionsAreAskedAboutOnBothSides() {
        val (a, b) = pair(*many)
        (1..3).forEach { a.disk.remove("n$it.md") }
        assertEquals(3, a.sync().stopped)
        b.sync()
        assertEquals(10, b.disk.size)
        assertEquals(0, a.sync(allow = true).stopped)
        assertEquals(3, b.sync().stopped)
        assertEquals(10, b.disk.size)
        b.sync(allow = true)
        assertEquals(7, b.disk.size)
    }

    @Test fun aFolderThatVanishedDeletesNothingForAnyone() {
        val (a, b) = pair(*many)
        a.disk.clear()
        assertTrue(a.sync(allow = true).folderGone)
        b.sync()
        assertEquals(10, b.disk.size)
    }

    @Test fun afterANewKeyEveryFileCanBeReadByANewcomer() {
        val (a, b) = pair("n.md" to "one\n", "p.png" to "png")
        keys.all[2] = ByteArray(32) { 2 }
        keys.epoch = 2
        settle(a, b)
        val late = Keys().apply {
            all.clear()
            all[2] = ByteArray(32) { 2 }
            epoch = 2
        }
        val c = Phone("c", keys = late)
        c.sync()
        assertEquals(a.disk, c.disk)
    }

    @Test fun someoneNotInTheGroupIsNotListenedTo() {
        val (a, b) = pair("n.md" to "one\n")
        b.disk["n.md"] = "forged\n"
        b.sync()
        members.remove("b")
        a.sync()
        assertEquals("one\n", a.disk["n.md"])
    }

    @Test fun aPictureFromOutsideIsAddedAndNeverReplaced() {
        val a = Phone("a", owner = true)
        val b = Phone("b")
        val c = Phone("c")
        a.disk["n.md"] = "![](../resources/p.png)\n"
        a.disk["../resources/p.png"] = "theirs"
        c.disk["../resources/p.png"] = "my own"
        a.sync()
        b.sync()
        c.sync()
        assertEquals("theirs", b.disk["../resources/p.png"])
        assertEquals("my own", c.disk["../resources/p.png"])
        a.disk["../Elsewhere.md"] = "a note"
        a.sync()
        b.sync()
        assertFalse("../Elsewhere.md" in b.disk)
        a.disk.remove("../resources/p.png")
        settle(a, b)
        assertEquals("theirs", b.disk["../resources/p.png"])
    }

    @Test fun aRoundThatStopsKeepsWhatItDidAndTheNextGoesOn() {
        val files = (1..83).map { "n$it.md" to "note $it\n" }.toTypedArray()
        val a = Phone("a", owner = true)
        val b = Phone("b")
        files.forEach { a.disk[it.first] = it.second }
        // The server stops answering after 40 files.
        var puts = 0
        group.trouble = { it.startsWith("put") && ++puts > 40 }
        assertTrue(a.sync().failed >= 3)
        group.trouble = { false }
        a.sync()
        assertEquals("only what was missing", 83, puts.let { group.files.size })
        var gets = 0
        group.trouble = { it.startsWith("get") && ++gets > 44 }
        b.sync()
        assertEquals(44, b.disk.size)
        group.trouble = { false }
        gets = 0
        group.asked.clear()
        b.sync()
        assertEquals(a.disk, b.disk)
        assertEquals("what was received is not read again", 39, group.asked.count { it.startsWith("get") })
        assertTrue("nor written back", group.asked.none { it.startsWith("put") })
    }

    @Test fun oneFileThatFailsDoesNotStopTheOthers() {
        val a = Phone("a", owner = true)
        many.forEach { a.disk[it.first] = it.second }
        a.sync()
        val bad = group.files.keys.first()
        group.trouble = { it == "get $bad" }
        val b = Phone("b")
        assertEquals(1, b.sync().failed)
        assertEquals(9, b.disk.size)
        group.trouble = { false }
        b.sync()
        assertEquals(10, b.disk.size)
    }

    @Test fun deletionsWaitUntilAllWasReadSoThatTheyAreCountedTogether() {
        val (a, b) = pair(*many)
        (1..5).forEach { a.disk.remove("n$it.md") }
        a.sync(allow = true)
        var gets = 0
        group.trouble = { it.startsWith("get") && ++gets > 2 }
        b.sync()
        assertEquals("nothing removed on a partial view", 10, b.disk.size)
        group.trouble = { false }
        assertEquals(5, b.sync().stopped)
        assertEquals(10, b.disk.size)
    }

    @Test fun unchangedFilesAreNotListedAgain() {
        val (a, b) = pair(*many)
        settle(a, b)
        group.asked.clear()
        b.sync()
        assertEquals(listOf("list objects"), group.asked)
    }

    @Test fun aPathThatLeadsAwayIsRefused() {
        val a = Phone("a", owner = true)
        a.disk["../../x.md"] = "no"
        a.disk[".obsidian/y"] = "no"
        a.disk["sub/../../z"] = "no"
        a.disk["ok.md"] = "yes"
        a.sync()
        val b = Phone("b")
        b.sync()
        assertEquals(setOf("ok.md"), b.disk.keys)
        assertNull(a.memory.files["../../x.md"])
        assertArrayEquals("yes".toByteArray(), b.read("ok.md"))
    }
}
