package io.github.vipemee.lilypad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PathsTest {
    @Test fun linksResolveFromTheNotesFolder() {
        assertEquals("work/resources/a b.png", Paths.resolve("work/meetings", "../resources/a%20b.png"))
        assertEquals("work/resources/a b.png", Paths.resolve("work/meetings", "../resources/a b.png"))
        assertEquals("work/meetings/été.md", Paths.resolve("work/meetings", "./%C3%A9t%C3%A9.md#part"))
        assertEquals("top.md", Paths.resolve("work", "/top.md"))
        assertEquals("work/x.png", Paths.resolve("work", "<x.png>"))
        assertEquals("100%.png", Paths.resolve("", "100%.png"))
    }

    @Test fun nothingLeadsOutsideTheNotesFolder() {
        for (bad in listOf("../x", "a/../../x", "/../x", "%2e%2e/x", "..%2Fx", "%2e%2e%2f%2e%2e%2fx", "a%5C..%5Cx", "a\\..\\x", "a%00b", "//host/x", "", ".", "#top")) {
            assertNull(bad, Paths.resolve("", bad))
        }
        assertNull(Paths.resolve("work", "../../Documents/x"))
        for (external in listOf("https://example.org/a.png", "mailto:a@example.org", "data:image/png;base64,AA", "file:///etc/passwd", "content://x")) {
            assertNull(external, Paths.resolve("work", external))
        }
    }

    @Test fun aWikiNameIsFoundNearFirst() {
        val paths = listOf("Plan.md", "work/Plan.md", "work/deep/Other.md", "work/img one.png")
        assertEquals("work/Plan.md", Paths.wiki("work", "Plan", paths))
        assertEquals("Plan.md", Paths.wiki("", "Plan|the plan", paths))
        assertEquals("work/deep/Other.md", Paths.wiki("", "other#x", paths))
        assertEquals("work/img one.png", Paths.wiki("work", "img one.png", paths))
        assertNull(Paths.wiki("", "Missing", paths))
        assertNull(Paths.wiki("", "../../etc/passwd", paths))
    }
}

class NoteTest {
    private val text = "---\r\ncreated: 2024-05-06T07:08:09Z\r\ntags: a\r\n---\r\n# Trip **plan**\r\n\r\nSee [the map](maps/a.md) and [[Other|that one]].\r\n" +
        "![web](https://example.org/a.png)\r\n![photo](<resources/my photo.jpg>)\r\n\r\n- [ ] pack\r\n- [x] book\r\n\r\n| a | b |\r\n|---|---|\r\n| 1 | 2 |\r\n" +
        "```\r\n# not a heading\r\n```\r\n## Day_1 notes ##\r\n"

    @Test fun headingsImageDateAndExcerpt() {
        val note = Note.parse(text)
        assertEquals(listOf("Trip plan", "Day_1 notes"), note.headings)
        assertEquals("<resources/my photo.jpg>", note.image)
        assertEquals(1714979289000L, note.created)
        assertEquals(
            listOf("Trip plan", "See the map and that one.", "\u2610 pack", "\u2611 book", "a  b", "1  2", "Day_1 notes"),
            note.excerpt(20).map { it.text },
        )
        assertEquals(2, note.excerpt(2).size)
        assertTrue(note.excerpt(1).single().heading)
        assertTrue("# not a heading" in note.plain())
    }

    @Test fun aRuleIsNotFrontMatter() {
        val note = Note.parse("---\nJust text\n---\nmore")
        assertNull(note.created)
        assertEquals(listOf("Just text", "more"), note.excerpt(5).map { it.text })
    }

    @Test fun anEmbeddedWikiImageCounts() {
        assertEquals("pic one.png", Note.parse("![[pic one.png|300]]").image)
        assertNull(Note.parse("![doc](a.pdf) ![[Other note]]").image)
    }
}

class SearchTest {
    private fun doc(id: String, title: String, body: String, headings: List<String> = emptyList(), modified: Long = 0) =
        Search.Doc(id, title, headings, body, modified)

    @Test fun foldingKeepsPositions() {
        val text = "Été À l'ÎLE, ça marche"
        assertEquals("ete a l'ile, ca marche", Search.fold(text))
        assertEquals(text.length, Search.fold(text).length)
        assertEquals(listOf("ete", "a", "l", "ile", "ca", "marche"), Search.words(Search.fold(text)))
    }

    @Test fun typosFollowTheLength() {
        val words = listOf("garden", "gardening", "warden", "gadren", "go", "ga", "harbour")
        assertEquals(listOf("gadren", "warden"), Search.close("garden", words, 10))
        assertEquals(emptyList<String>(), Search.close("go", words, 10))
        assertEquals(listOf("gardening"), Search.close("gardenning", words, 10))
        assertEquals(3, Search.distance("abcdef", "uvwxyz", 2))
    }

    @Test fun titleThenHeadingThenBodyAndExactThenPrefixThenTypo() {
        val docs = listOf(
            doc("body", "x", "a frog here"),
            doc("heading", "x", "text", headings = listOf("Frog")),
            doc("titlePrefix", "Frogs", "text"),
            doc("title", "Frog", "text"),
            doc("bodyPrefix", "x", "frogs"),
            doc("bodyTypo", "x", "forg"),
            doc("none", "x", "toad"),
        )
        val typos = mapOf("frog" to listOf("forg"))
        assertEquals(
            listOf("title", "titlePrefix", "heading", "body", "bodyPrefix", "bodyTypo"),
            Search.rank(listOf("frog"), typos, docs, 80).map { it.id },
        )
    }

    @Test fun everyTermIsNeededAndTheExtractShowsTheFirstMatch() {
        val long = "start ".repeat(40) + "the Étang near the old mill " + "end ".repeat(40)
        val hit = Search.rank(Search.terms("etang MILL"), emptyMap(), listOf(doc("a", "Walk", long), doc("b", "Walk", "etang only")), 80).single()
        assertEquals("a", hit.id)
        assertEquals(listOf("Étang", "mill"), hit.marks.map { hit.extract.substring(it.first, it.last + 1) })
        assertTrue(hit.extract.startsWith("\u2026"))
        assertEquals(listOf("etang", "mill"), hit.words)
    }

    @Test fun sortingPinsFirstAndNumbersByValue() {
        val cards = listOf(
            Card("a", "Note 10", 3, 1, 0), Card("b", "note 2", 1, 3, 5), Card("c", "Écran", 2, 2, 0),
        )
        assertEquals(listOf("c", "b", "a"), Sorting.sort(cards, Sort.TITLE, emptySet()).map { it.path })
        assertEquals(listOf("a", "c", "b"), Sorting.sort(cards, Sort.MODIFIED, emptySet()).map { it.path })
        assertEquals(listOf("b", "c", "a"), Sorting.sort(cards, Sort.CREATED, emptySet()).map { it.path })
        assertEquals(listOf("b", "a", "c"), Sorting.sort(cards, Sort.OPENED, emptySet()).map { it.path })
        assertEquals(listOf("c", "a", "b"), Sorting.sort(cards, Sort.MODIFIED, setOf("c")).map { it.path })
    }
}

class SyncTest {
    /** A server folder: path to content; folder tags change with anything below them. */
    private class Server : NotesSource {
        val files = LinkedHashMap<String, String>()
        val asked = ArrayList<String>()
        val broken = HashSet<String>()
        var down = false
        var date = 1000L

        override fun list(folder: String): List<Remote> {
            if (down) throw IOException("offline")
            asked.add("list $folder")
            val prefix = if (folder.isEmpty()) "" else "$folder/"
            return files.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.groupBy { it.substringBefore('/') }.map { (name, below) ->
                val isFolder = '/' in below.first()
                val path = prefix + name
                val tag = files.filterKeys { it == path || it.startsWith("$path/") }.entries.joinToString().hashCode().toString()
                Remote(name, tag, isFolder, date)
            }
        }

        override fun get(path: String): ByteArray {
            if (down || path in broken) throw IOException("offline")
            asked.add("get $path")
            return files.getValue(path).toByteArray()
        }
    }

    private class Memory : Mirror {
        val files = HashMap<String, String>()
        override fun write(path: String, data: ByteArray) {
            files[path] = String(data)
        }
        override fun delete(path: String) {
            files.remove(path)
        }
        override fun exists(path: String) = path in files
        override fun read(path: String) = files[path]?.toByteArray()
    }

    private val server = Server().apply {
        files["a.md"] = "A"
        files["work/b.md"] = "B"
        files["work/resources/p.png"] = "png"
        files["work/.hidden.md"] = "no"
        files[".obsidian/c"] = "no"
    }
    private val mirror = Memory()
    private var saved = ""
    private var pictures = true

    private fun sync(full: Boolean = false, cancelled: () -> Boolean = { false }): SyncResult {
        server.asked.clear()
        val state = if (saved.isEmpty()) SyncState() else SyncState.fromJson(saved)
        return Sync(server, mirror, state, { pictures }, { saved = it.toJson() }, cancelled).run(full)
    }

    @Test fun copiesWhatIsVisibleAndAsksOnlyForChanges() {
        assertEquals(listOf("a.md", "work/b.md", "work/resources/p.png"), sync().written)
        assertEquals(setOf("a.md", "work/b.md", "work/resources/p.png"), mirror.files.keys)
        assertTrue(sync().written.isEmpty())
        assertEquals(listOf("list "), server.asked)
        sync(full = true)
        assertEquals(listOf("list ", "list work", "list work/resources"), server.asked)

        server.files["work/b.md"] = "B2"
        server.date = 2000
        assertEquals(listOf("work/b.md"), sync().written)
        assertEquals("B2", mirror.files["work/b.md"])
        val item = SyncState.fromJson(saved).items.getValue("work/b.md")
        assertEquals(1000L, item.created)
        assertEquals(2000L, item.modified)
    }

    @Test fun whatTheServerRemovedGoesAway() {
        sync()
        server.files.remove("work/b.md")
        server.files.remove("work/resources/p.png")
        assertEquals(listOf("work/b.md", "work/resources/p.png"), sync().removed.sorted())
        assertEquals(setOf("a.md"), mirror.files.keys)
    }

    @Test fun anEmptyServerFolderRemovesNothing() {
        sync()
        server.files.clear()
        assertTrue(sync().emptyRemote)
        assertEquals(3, mirror.files.size)
    }

    @Test fun aFailedListingChangesNothing() {
        sync()
        val before = saved
        server.down = true
        assertThrows(IOException::class.java) { sync() }
        assertEquals(before, saved)
        assertEquals(3, mirror.files.size)
    }

    @Test fun aFileNotReadIsAskedAgain() {
        server.broken.add("work/b.md")
        assertEquals(1, sync().failed)
        server.broken.clear()
        assertEquals(listOf("work/b.md"), sync().written)
    }

    @Test fun picturesFollowThePolicyAndComeWhenItAllows() {
        pictures = false
        assertEquals(listOf("a.md", "work/b.md"), sync().written)
        pictures = true
        assertEquals(listOf("work/resources/p.png"), sync().written)
    }

    @Test fun cancellingStopsBeforeWriting() {
        assertThrows(Cancelled::class.java) { sync(cancelled = { true }) }
        assertTrue(mirror.files.isEmpty())
        assertFalse(saved.isNotEmpty())
    }
}
