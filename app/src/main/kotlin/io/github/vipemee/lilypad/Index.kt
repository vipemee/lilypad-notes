package io.github.vipemee.lilypad

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.vipemee.lilypad.core.ExcerptLine
import io.github.vipemee.lilypad.core.Note
import io.github.vipemee.lilypad.core.Paths
import io.github.vipemee.lilypad.core.Search

/** A note as the lists show it. */
class NoteRow(
    val path: String,
    val title: String,
    val excerpt: List<ExcerptLine>,
    val image: String?,
    val created: Long,
    val modified: Long,
)

/**
 * The notes of the copy, ready for the lists and the search: a SQLite full-text index on title, headings
 * and body, with accents removed. It can be rebuilt from the copy at any time.
 */
class Index(context: Context) : SQLiteOpenHelper(context, "index.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes (id INTEGER PRIMARY KEY, path TEXT UNIQUE NOT NULL, folder TEXT NOT NULL, title TEXT NOT NULL, " +
                "headings TEXT NOT NULL, body TEXT NOT NULL, excerpt TEXT NOT NULL, image TEXT, created INTEGER NOT NULL, " +
                "modified INTEGER NOT NULL, tag TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX notes_folder ON notes (folder)")
        db.execSQL("CREATE VIRTUAL TABLE words USING fts4(title, headings, body, tokenize=unicode61)")
        // The vocabulary of the index, for the words close to a mistyped one.
        db.execSQL("CREATE VIRTUAL TABLE vocabulary USING fts4aux(words)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Path to the version indexed. */
    fun tags(): Map<String, String> = readableDatabase.rawQuery("SELECT path, tag FROM notes", null).use { c ->
        buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
    }

    fun put(path: String, note: Note, created: Long, modified: Long, tag: String, excerptLines: Int, maxChars: Int) {
        val title = Search.normalize(Paths.title(path))
        val headings = Search.normalize(note.headings.joinToString("\n")).take(minOf(maxChars, 20_000))
        val body = Search.normalize(note.plain()).take(maxChars)
        val excerpt = note.excerpt(excerptLines).joinToString("\n") { (if (it.heading) "#" else " ") + it.text.take(300) }
        write { db ->
            delete(db, path)
            val values = ContentValues().apply {
                put("path", path)
                put("folder", Paths.parent(path))
                put("title", title)
                put("headings", headings)
                put("body", body)
                put("excerpt", excerpt)
                put("image", note.image)
                put("created", created)
                put("modified", modified)
                put("tag", tag)
            }
            val id = db.insertOrThrow("notes", null, values)
            db.insertOrThrow(
                "words", null,
                ContentValues().apply {
                    put("docid", id)
                    put("title", Search.fold(title))
                    put("headings", Search.fold(headings))
                    put("body", Search.fold(body))
                },
            )
        }
    }

    fun remove(paths: Collection<String>) = write { db -> paths.forEach { delete(db, it) } }

    private fun delete(db: SQLiteDatabase, path: String) {
        db.execSQL("DELETE FROM words WHERE docid IN (SELECT id FROM notes WHERE path = ?)", arrayOf(path))
        db.delete("notes", "path = ?", arrayOf(path))
    }

    fun clear() = write { db ->
        db.execSQL("DELETE FROM words")
        db.execSQL("DELETE FROM notes")
    }

    private fun write(work: (SQLiteDatabase) -> Unit) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            work(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun notes(folder: String): List<NoteRow> = rows("folder = ?", arrayOf(folder))

    fun note(path: String): NoteRow? = rows("path = ?", arrayOf(path)).firstOrNull()

    private fun rows(where: String, args: Array<String>): List<NoteRow> =
        readableDatabase.rawQuery("SELECT path, title, excerpt, image, created, modified FROM notes WHERE $where", args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val excerpt = c.getString(2).split('\n').filter { it.isNotEmpty() }.map { ExcerptLine(it.drop(1), it[0] == '#') }
                    add(NoteRow(c.getString(0), c.getString(1), excerpt, if (c.isNull(3)) null else c.getString(3), c.getLong(4), c.getLong(5)))
                }
            }
        }

    private fun ids(match: String): Set<Long> = readableDatabase.rawQuery("SELECT docid FROM words WHERE words MATCH ?", arrayOf(match))
        .use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    private fun vocabulary(): List<String> = readableDatabase.rawQuery("SELECT term FROM vocabulary WHERE col = '*'", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** Notes holding every word of [query]; close words are tried for a word found in fewer than [few] notes. */
    fun search(query: String, few: Int, max: Int, extractLength: Int = 160): List<Pair<Search.Hit, String>> {
        val terms = Search.terms(query)
        if (terms.isEmpty()) return emptyList()
        val typos = HashMap<String, List<String>>()
        val words by lazy { vocabulary() }
        var candidates: Set<Long>? = null
        for (term in terms) {
            // Terms are letters and digits only: nothing of the query language can come through.
            var found = ids("$term*")
            if (found.size < few) {
                val close = Search.close(term, words, 8)
                typos[term] = close
                close.forEach { found = found + ids(it) }
            }
            candidates = candidates?.intersect(found) ?: found
        }
        if (candidates.isNullOrEmpty()) return emptyList()
        val titles = HashMap<String, String>()
        val docs = candidates.chunked(500).flatMap { chunk ->
            readableDatabase.rawQuery("SELECT path, title, headings, body, modified FROM notes WHERE id IN (${chunk.joinToString(",")})", null).use { c ->
                buildList { while (c.moveToNext()) add(doc(c, titles)) }
            }
        }
        return Search.rank(terms, typos, docs, extractLength).take(max).map { it to titles.getValue(it.id) }
    }

    private fun doc(c: Cursor, titles: MutableMap<String, String>): Search.Doc {
        titles[c.getString(0)] = c.getString(1)
        return Search.Doc(c.getString(0), c.getString(1), c.getString(2).split('\n'), c.getString(3), c.getLong(4))
    }
}
