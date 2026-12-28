package io.github.vipemee.lilypad.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object AesGcm {
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }

    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray {
        require(sealed.size >= 28) { "too short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
        c.updateAAD(aad)
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

/** Keys of the group, one per epoch; old ones are kept to read what was written before. */
interface ShareKeys {
    val epoch: Long
    fun key(epoch: Long): ByteArray?
}

/** The group folder, as relative paths. */
interface ShareRemote {
    /** Names directly under [folder] with a version tag; empty when the folder does not exist. */
    fun list(folder: String): List<Pair<String, String>>
    fun get(path: String): ByteArray
    fun put(path: String, data: ByteArray)
    /** No error when it exists. */
    fun mkdir(folder: String)
}

/**
 * The shared folder on this phone. Paths are relative to it; "../x" is a picture outside it that the one who
 * shares chose to send along.
 */
interface ShareLocal {
    /** The files there are. */
    fun files(): Set<String>
    /** Null when the content is not on the phone and cannot be fetched now. */
    fun read(path: String): ByteArray?
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
}

/**
 * One version of a shared file: the digest of its content ([GONE] when deleted), its number, and the digests of
 * the versions it comes from, newest first.
 */
class Version(val hash: String, val number: Int, val history: List<String>) {
    val deleted: Boolean get() = hash == GONE

    companion object {
        const val GONE = "-"
        const val HISTORY = 20
    }
}

/** What this phone knows of one shared folder; the app keeps it with the group, encrypted. */
class ShareMemory(
    val files: MutableMap<String, Version> = LinkedHashMap(),
    /** What was last written to the group folder for each file. */
    val written: MutableMap<String, String> = HashMap(),
    /** Files of the group folder already taken in, with their tag. */
    val seen: MutableMap<String, String> = HashMap(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("files", JSONObject().also { o ->
            files.forEach { (p, v) -> o.put(p, JSONArray().put(v.hash).put(v.number).put(JSONArray(v.history))) }
        })
        .put("written", JSONObject(written as Map<*, *>))
        .put("seen", JSONObject(seen as Map<*, *>))

    companion object {
        fun fromJson(o: JSONObject?): ShareMemory {
            val m = ShareMemory()
            if (o == null) return m
            val f = o.getJSONObject("files")
            f.keys().forEach { p ->
                val a = f.getJSONArray(p)
                val h = a.getJSONArray(2)
                m.files[p] = Version(a.getString(0), a.getInt(1), (0 until h.length()).map { h.getString(it) })
            }
            o.getJSONObject("written").let { j -> j.keys().forEach { m.written[it] = j.getString(it) } }
            o.getJSONObject("seen").let { j -> j.keys().forEach { m.seen[it] = j.getString(it) } }
            return m
        }
    }
}

class ShareResult(
    /** Files of this phone written or deleted because of others. */
    var applied: Int = 0,
    var sent: Int = 0,
    val conflicts: MutableList<String> = ArrayList(),
    var unreadable: Int = 0,
    /** Files that could not be exchanged this time; they are next time. */
    var failed: Int = 0,
    /** Too many files would be deleted, here or for the others: nothing was done, and the user is asked. */
    var stopped: Int = 0,
    /** The shared folder is not there any more on this phone: nothing is deleted for anyone. */
    var folderGone: Boolean = false,
)

/**
 * Shares one folder through the encrypted group folder. Each phone writes only its own copy of each file,
 * `objects/<fileId>/<memberId>.bin`, so uploads never collide; what is not text goes once to `blobs/`. A file
 * is told by its path: a rename is a deletion and a new file.
 *
 * Reading merges the copies of the others into this phone's folder: a newer version is taken, changes of
 * different lines are merged, and else both are kept, the same way on every phone.
 */
class ShareSync(
    private val groupId: String,
    private val member: String,
    private val members: Set<String>,
    private val remote: ShareRemote,
    private val local: ShareLocal,
    private val memory: ShareMemory,
    private val keys: ShareKeys,
    /** Texts of the versions seen, to merge from. */
    private val bases: File,
    /** Whether this phone is the one that sends pictures from outside the folder. */
    private val owner: Boolean,
    /** Deletions above this share of the files stop the sync until the user agrees. */
    private val percent: Int,
    private val allow: Boolean = false,
    /** List every file's folder again, also those that seem unchanged. */
    private val full: Boolean = true,
    private val progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    private val failure: (Exception) -> Unit = {},
    /** Folders of the group listed at once. */
    private val parallel: Int = 1,
) {
    /** A version read from the group folder. */
    private class Remote(val source: String, val tag: String, val path: String, val version: Version, val text: ByteArray?, val blob: String?, val epoch: Long)

    /** Also to be looked at when [run] fails half way. */
    val result = ShareResult()
    private val failures = Failures()
    /** The folders there are under objects/. */
    private val there = HashSet<String>()
    /** Whether everything could be read: deletions wait for that. */
    var complete = true
        private set

    /** One file's trouble; false when the server or network is what fails. */
    private fun trouble(e: IOException): Boolean {
        result.failed++
        failure(e)
        return !failures.failed(e)
    }

    private fun outside(path: String) = path.startsWith("../")

    private fun usable(path: String): Boolean {
        val parts = (if (outside(path)) path.removePrefix("../") else path).split('/')
        return parts.all { Paths.isSafeName(it) && !Paths.isHidden(it) }
    }

    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private fun base(hash: String) = File(bases, hash)

    private fun keep(path: String, hash: String, data: ByteArray) {
        if (Names.isText(path) && !base(hash).exists()) writeSafely(base(hash), data)
    }

    private fun union(vararg lists: List<String>) = lists.flatMap { it }.distinct().take(Version.HISTORY)

    /**
     * What the others changed is taken in file by file as it is read, so that a round that stops has kept what
     * it did. Deletions wait until all was read, to be counted together.
     */
    fun run(): ShareResult {
        if (!commit()) return result
        val before = alive().size
        val deletions = ArrayList<Remote>()
        val folders = remote.list("objects").filter { ID.matches(it.first) }
        there.addAll(folders.map { it.first })
        val scanned = LinkedHashMap<String, Pair<String, List<Pair<String, String>>>>()
        val changed = folders.filter { (id, tag) -> full || tag.isEmpty() || memory.seen["objects/$id"] != tag }
        var done = 0
        inOrder(changed, parallel, { remote.list("objects/${it.first}") }) { (id, folderTag), listing ->
            progress(done++, changed.size)
            val versions = read(id, folderTag, listing, scanned) ?: return@inOrder false
            for (t in versions.sortedBy { it.version.number }) {
                if (t.version.deleted && !outside(t.path)) deletions.add(t) else apply(t)
            }
            true
        }
        progress(changed.size, changed.size)
        if (complete) {
            if (tooMany(deletions, before)) return result
            deletions.sortedBy { it.version.number }.forEach { apply(it) }
        }
        // A folder whose files were all taken in is not listed again while it stays as it is.
        for ((id, scan) in scanned) {
            val (folderTag, files) = scan
            if (files.all { (source, tag) -> memory.seen[source] == tag }) memory.seen["objects/$id"] = folderTag
            else memory.seen.remove("objects/$id")
        }
        send()
        return result
    }

    private fun apply(t: Remote) {
        try {
            take(t)
        } catch (e: IOException) {
            trouble(e)
        }
    }

    private fun alive() = memory.files.filter { !it.value.deleted && !outside(it.key) }.keys

    /** What changed on this phone since last time becomes a new version. */
    private fun commit(): Boolean {
        val present = local.files().filter { usable(it) }.toSet()
        val alive = alive()
        val missing = alive - present
        if (alive.isNotEmpty() && present.none { !outside(it) }) {
            result.folderGone = true
            return false
        }
        if (!allow && Removals.ask(missing.size, alive.size, percent)) {
            result.stopped = missing.size
            return false
        }
        for (path in present) {
            val data = local.read(path) ?: continue
            val hash = digest(data)
            val old = memory.files[path]
            if (old?.hash == hash) continue
            keep(path, hash, data)
            memory.files[path] = if (old == null) Version(hash, 1, emptyList())
            else Version(hash, old.number + 1, union(listOf(old.hash), old.history))
        }
        for (path in missing) {
            val old = memory.files.getValue(path)
            memory.files[path] = Version(Version.GONE, old.number + 1, union(listOf(old.hash), old.history))
        }
        return true
    }

    private fun aad(path: String, epoch: Long) = "$groupId/$path@$epoch".toByteArray()

    private fun openSealed(path: String, data: ByteArray): Pair<Long, ByteArray>? {
        val epoch = ByteBuffer.wrap(data, 0, 8).long
        val key = keys.key(epoch) ?: return null
        return epoch to AesGcm.open(key, data.copyOfRange(8, data.size), aad(path, epoch))
    }

    private fun sealed(path: String, plain: ByteArray): ByteArray {
        val key = keys.key(keys.epoch) ?: throw IOException("no key")
        return ByteBuffer.allocate(8).putLong(keys.epoch).array() + AesGcm.seal(key, plain, aad(path, keys.epoch))
    }

    /** The new versions of one file; null when the server cannot be had any more. */
    private fun read(id: String, folderTag: String, listing: () -> List<Pair<String, String>>, scanned: MutableMap<String, Pair<String, List<Pair<String, String>>>>): List<Remote>? {
        val out = ArrayList<Remote>()
        val listed = try {
            listing().also { failures.succeeded() }
        } catch (e: IOException) {
            complete = false
            return if (trouble(e)) out else null
        }
        val others = ArrayList<Pair<String, String>>()
        for ((file, tag) in listed) {
                val author = file.removeSuffix(".bin")
                if (author == member) continue
                val source = "objects/$id/$file"
                others.add(source to tag)
                // Not yet known as a member: looked at again later.
                if (author !in members || memory.seen[source] == tag) continue
                try {
                    val data = remote.get(source)
                    failures.succeeded()
                    val opened = openSealed(source, data)
                    if (opened == null) {
                        result.unreadable++ // not marked seen: its author writes it again for the new key
                        continue
                    }
                    val o = JSONObject(String(opened.second))
                    val path = o.getString("path")
                    require(usable(path) && digest(path.toByteArray()) == id) { "bad path" }
                    val h = o.getJSONArray("history")
                    val version = Version(o.getString("hash"), o.getInt("number"), (0 until h.length()).map { h.getString(it) })
                    require(version.deleted || HASH.matches(version.hash))
                    out.add(
                        Remote(
                            source, tag, path, version,
                            if (o.has("text")) Base64.getDecoder().decode(o.getString("text")) else null,
                            o.optString("blob").takeIf { HASH.matches(it) }, opened.first,
                        ),
                    )
                } catch (e: IOException) {
                    complete = false
                    if (!trouble(e)) return null
                } catch (e: Exception) {
                    result.unreadable++ // damaged or forged: the other copies still count
                }
        }
        if (folderTag.isNotEmpty()) scanned[id] = folderTag to others
        return out
    }

    private fun tooMany(incoming: List<Remote>, before: Int): Boolean {
        val alive = alive()
        val going = incoming.filter { t ->
            val mine = memory.files[t.path]
            t.version.deleted && t.path in alive && mine != null && mine.hash in t.version.history && t.version.number > mine.number
        }.map { it.path }.toSet()
        if (allow || !Removals.ask(going.size, before, percent)) return false
        result.stopped = going.size
        return true
    }

    /** The content of a version; null when it cannot be had now. */
    private fun content(t: Remote): ByteArray? {
        val data = t.text ?: t.blob?.let { name ->
            val at = "blobs/$name.bin"
            try {
                openSealed(at, remote.get(at))?.second
            } catch (e: IOException) {
                trouble(e)
                null
            } catch (e: Exception) {
                if (e is SecurityException) throw e
                null
            }
        }
        return data?.takeIf { digest(it) == t.version.hash }
    }

    private fun write(path: String, data: ByteArray) {
        if (local.read(path)?.contentEquals(data) == true) return
        local.write(path, data)
        result.applied++
    }

    private fun take(t: Remote) {
        val theirs = t.version
        if (outside(t.path)) {
            // Only ever added: a file outside the shared folder is never replaced nor deleted.
            // Pictures and attachments only: a note is never put outside the shared folder.
            if (!owner && !theirs.deleted && !Paths.isNote(t.path) && t.path !in local.files()) {
                write(t.path, content(t) ?: return)
            }
            memory.seen[t.source] = t.tag
            return
        }
        val mine = memory.files[t.path]
        val newest = maxOf(mine?.number ?: 0, theirs.number)
        when {
            // A file that could not be read is not deleted: it is compared at a later round.
            mine == null -> if (theirs.deleted && t.path in local.files() || !adopt(t, theirs)) return
            mine.hash == theirs.hash -> memory.files[t.path] = Version(mine.hash, newest, union(mine.history, theirs.history))
            theirs.number > mine.number && mine.hash in theirs.history -> if (!adopt(t, theirs)) return
            theirs.number <= mine.number && theirs.hash in mine.history -> Unit // old news
            // A change beats a deletion made without knowing of it.
            theirs.deleted -> memory.files[t.path] = Version(mine.hash, newest, union(mine.history, listOf(theirs.hash)))
            mine.deleted -> if (!adopt(t, Version(theirs.hash, newest + 1, union(listOf(mine.hash), theirs.history)))) return
            else -> if (!concurrent(t, mine)) return
        }
        memory.seen[t.source] = t.tag
    }

    private fun adopt(t: Remote, version: Version): Boolean {
        if (version.deleted) {
            if (t.path in local.files()) {
                local.delete(t.path)
                result.applied++
            }
        } else {
            val data = content(t) ?: return false
            write(t.path, data)
            keep(t.path, version.hash, data)
        }
        memory.files[t.path] = version
        // Already in the group folder under its author: no need to write it again, until the key changes.
        if (version === t.version && t.epoch == keys.epoch) memory.written[t.path] = "${t.epoch}:${version.number}:${version.hash}"
        return true
    }

    private fun concurrent(t: Remote, mine: Version): Boolean {
        val theirs = t.version
        val other = content(t) ?: return false
        val own = local.read(t.path) ?: return false
        keep(t.path, theirs.hash, other)
        val number = maxOf(mine.number, theirs.number) + 1
        val from = mine.history.firstOrNull { it in theirs.history && base(it).isFile }
        val merged = if (from != null && Names.isText(t.path)) merge(base(from).readBytes(), own, other) else null
        if (merged != null) {
            val hash = digest(merged)
            write(t.path, merged)
            keep(t.path, hash, merged)
            memory.files[t.path] = Version(hash, number, union(listOf(mine.hash, theirs.hash), mine.history, theirs.history))
            return true
        }
        // Both are kept. Every phone chooses alike, so that they end up with the same two files.
        val minePrevails = mine.hash > theirs.hash
        val loser = if (minePrevails) theirs.hash else mine.hash
        val lost = if (minePrevails) other else own
        val copy = Names.conflict(t.path, loser.take(6))
        if (memory.files[copy] == null && copy !in local.files()) {
            write(copy, lost)
            keep(copy, loser, lost)
            memory.files[copy] = Version(loser, 1, emptyList())
            result.conflicts.add(copy)
        }
        val winner = if (minePrevails) mine.hash else theirs.hash
        if (!minePrevails) write(t.path, other)
        memory.files[t.path] = Version(winner, number, union(listOf(loser), mine.history, theirs.history))
        return true
    }

    private fun merge(base: ByteArray, a: ByteArray, b: ByteArray): ByteArray? {
        val (o, x, y) = listOf(base, a, b).map { Editable.decode(it) ?: return null }
        return Lines.merge(o, x, y)?.toByteArray()
    }

    private fun send() {
        var blobs: Set<String>? = null
        val made = HashSet<String>()
        fun mkdir(folder: String) {
            if (made.add(folder)) remote.mkdir(folder)
        }
        val epoch = keys.epoch
        // Written again after a change, and after a new key so that newcomers can read it.
        fun mark(version: Version) = "$epoch:${version.number}:${version.hash}"
        val todo = memory.files.filter { (path, version) -> (owner || !outside(path)) && memory.written[path] != mark(version) }
        var done = 0
        fun one(path: String, version: Version) {
            val o = JSONObject().put("path", path).put("hash", version.hash).put("number", version.number)
                .put("history", JSONArray(version.history))
            if (!version.deleted) {
                val data = base(version.hash).takeIf { it.isFile }?.readBytes() ?: local.read(path)?.takeIf { digest(it) == version.hash } ?: return
                if (Names.isText(path)) {
                    o.put("text", Base64.getEncoder().encodeToString(data))
                } else {
                    // Named so that the server cannot tell which picture it is.
                    val name = digest((keys.key(epoch) ?: return) + version.hash.toByteArray())
                    val there = blobs ?: remote.list("blobs").map { it.first }.toSet().also { blobs = it }
                    if ("$name.bin" !in there) {
                        mkdir("blobs")
                        remote.put("blobs/$name.bin", sealed("blobs/$name.bin", data))
                        blobs = there + "$name.bin"
                    }
                    o.put("blob", name)
                }
            }
            val id = digest(path.toByteArray())
            if (id !in there) {
                mkdir("objects")
                mkdir("objects/$id")
            }
            val at = "objects/$id/$member.bin"
            remote.put(at, sealed(at, o.toString().toByteArray()))
            memory.written[path] = mark(version)
            result.sent++
        }
        for ((path, version) in todo) {
            progress(done++, todo.size)
            try {
                one(path, version)
                failures.succeeded()
            } catch (e: IOException) {
                if (!trouble(e)) throw e
            }
        }
        progress(todo.size, todo.size)
    }

    /** Forgets the texts no file of [memory] can be merged from any more. */
    fun prune() {
        val wanted = memory.files.values.flatMap { listOf(it.hash) + it.history }.toSet()
        bases.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
    }

    private companion object {
        val ID = Regex("[0-9a-f]{64}")
        val HASH = Regex("[0-9a-f]{64}")
    }
}
