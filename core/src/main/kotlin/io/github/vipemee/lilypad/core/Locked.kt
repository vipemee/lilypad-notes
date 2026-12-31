package io.github.vipemee.lilypad.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * Locked folders: the format is written down in docs/LOCKED.md, and LilyPad Notes Desktop (its own repository) reads the
 * same test vectors.
 */

private fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { update(it) }
        doFinal()
    }

private fun random(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }

/** base64url without padding. */
object B64u {
    fun encode(data: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(data)

    /** Null when [text] is not exactly what [encode] writes. */
    fun decode(text: String): ByteArray? = runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull()?.takeIf { encode(it) == text }
}

/** A name too long to be encrypted: a server's names have 255 letters at most. */
class NameTooLong : IOException("name too long to be encrypted")

/** The key of one locked folder. [salt]: 4 bytes counting the times it was locked, then 12 random ones. */
class FolderKey(val key: ByteArray, val salt: ByteArray) {
    private val content = hmac(key, "lilypad content".toByteArray())
    private val names = hmac(key, "lilypad names".toByteArray())
    private val nameTags = hmac(key, "lilypad name tags".toByteArray())

    val times: Int get() = ByteBuffer.wrap(salt).int
    val id: String = hmac(key, "lilypad id".toByteArray()).copyOf(8).joinToString("") { "%02x".format(it) }
    /** Only who has the key can say that the folder is locked no more. */
    val unlocked: String = B64u.encode(hmac(key, "lilypad unlocked".toByteArray()))

    /** The same name always gives the same one, so that a file is found again. */
    fun sealName(name: String): String {
        val plain = name.toByteArray()
        if (plain.size > MAX_NAME) throw NameTooLong()
        val iv = hmac(nameTags, plain).copyOf(16)
        return B64u.encode(iv + ctr(iv, plain)) + EXTENSION
    }

    /** Null when it was not made with this key. */
    fun openName(sealed: String): String? {
        if (!sealed.endsWith(EXTENSION)) return null
        val data = B64u.decode(sealed.removeSuffix(EXTENSION))?.takeIf { it.size > 16 } ?: return null
        val iv = data.copyOf(16)
        val plain = ctr(iv, data.copyOfRange(16, data.size))
        return if (MessageDigest.isEqual(iv, hmac(nameTags, plain).copyOf(16))) String(plain) else null
    }

    private fun ctr(iv: ByteArray, data: ByteArray): ByteArray = Cipher.getInstance("AES/CTR/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(names, "AES"), IvParameterSpec(iv))
        doFinal(data)
    }

    fun seal(data: ByteArray): ByteArray = MAGIC + AesGcm.seal(content, data, MAGIC)

    fun open(sealed: ByteArray): ByteArray {
        if (sealed.size < MAGIC.size + 28 || !sealed.copyOf(MAGIC.size).contentEquals(MAGIC)) throw IOException("damaged: not a locked file")
        return try {
            AesGcm.open(content, sealed.copyOfRange(MAGIC.size, sealed.size), MAGIC)
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("damaged: cannot be decrypted")
        }
    }

    companion object {
        const val EXTENSION = ".lilypad"
        const val MAX_NAME = 169
        val MAGIC = "LPL1".toByteArray()

        fun of(master: ByteArray, salt: ByteArray) = FolderKey(hmac(master, "lilypad folder".toByteArray(), salt), salt)
        fun salt(times: Int): ByteArray = ByteBuffer.allocate(16).putInt(times).put(random(12)).array()
    }
}

/** The recovery key, as written on paper: the master key and a checksum, in groups of four. */
object RecoveryKey {
    private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    private fun check(master: ByteArray) = MessageDigest.getInstance("SHA-256").digest("lilypad recovery".toByteArray() + master).copyOf(3)

    fun show(master: ByteArray): String {
        var n = BigInteger(1, master + check(master))
        val out = StringBuilder()
        repeat(56) {
            out.append(LETTERS[n.and(BigInteger.valueOf(31)).toInt()])
            n = n.shiftRight(5)
        }
        return out.reverse().chunked(4).joinToString(" ")
    }

    /** Null when a letter is wrong or missing. */
    fun read(typed: String): ByteArray? {
        val text = typed.uppercase().replace('O', '0').replace('I', '1').replace('L', '1').filter { it.isLetterOrDigit() }
        if (text.length != 56 || text.any { it !in LETTERS }) return null
        var n = BigInteger.ZERO
        for (c in text) n = n.shiftLeft(5).or(BigInteger.valueOf(LETTERS.indexOf(c).toLong()))
        val bytes = n.toByteArray().let { b -> ByteArray(maxOf(0, 35 - b.size)) + b.copyOfRange(maxOf(0, b.size - 35), b.size) }
        val master = bytes.copyOf(32)
        return master.takeIf { MessageDigest.isEqual(check(it), bytes.copyOfRange(32, 35)) }
    }
}

/** A computer that was given the keys: [publicKey] and [secret] come from the QR code it showed. */
class Computer(val id: String, val name: String, val publicKey: ByteArray, val secret: ByteArray, val since: Long) {
    /** Shown on both screens. */
    val code: String get() = "%06d".format((ByteBuffer.wrap(hmac(secret, "lilypad code".toByteArray(), id.toByteArray(), publicKey)).int.toLong() and 0xffffffffL) % 1_000_000)

    /** [text], for this computer only. */
    fun seal(text: String): ByteArray {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(point(publicKey), true)
            generateSecret()
        }
        val w = (pair.public as ECPublicKey).w
        val mine = byteArrayOf(4) + fixed(w.affineX) + fixed(w.affineY)
        val sealed = AesGcm.seal(key(shared, mine), text.toByteArray(), "lilypad bridge $id".toByteArray())
        return JSONObject().put("v", 1).put("epk", B64u.encode(mine)).put("ct", B64u.encode(sealed)).toString().toByteArray()
    }

    private fun key(shared: ByteArray, epk: ByteArray) = hmac(hmac(secret, shared), "lilypad bridge keys".toByteArray(), epk, publicKey, byteArrayOf(1))

    companion object {
        private val PARAMS: ECParameterSpec by lazy {
            AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
        }

        private fun fixed(n: BigInteger) = n.toByteArray().let { b -> if (b.size >= 32) b.copyOfRange(b.size - 32, b.size) else ByteArray(32 - b.size) + b }

        /** Throws when it is not a point of the curve. */
        private fun point(raw: ByteArray): java.security.PublicKey {
            require(raw.size == 65 && raw[0] == 4.toByte()) { "not a key" }
            val x = BigInteger(1, raw.copyOfRange(1, 33))
            val y = BigInteger(1, raw.copyOfRange(33, 65))
            val p = (PARAMS.curve.field as ECFieldFp).p
            require(x < p && y < p && y.pow(2).mod(p) == (x.pow(3) + PARAMS.curve.a * x + PARAMS.curve.b).mod(p)) { "not a key" }
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), PARAMS))
        }

        private val LINK = Regex("lilypad://computer\\?v=1&id=([0-9a-f]{32})&k=([A-Za-z0-9_-]{87})&s=([A-Za-z0-9_-]{22})&n=([^&]{0,200})")

        /** From the link in the QR code; null when it is not one. */
        fun parse(link: String, now: Long): Computer? {
            val (id, k, s, n) = LINK.matchEntire(link.trim())?.destructured ?: return null
            val key = B64u.decode(k) ?: return null
            val secret = B64u.decode(s) ?: return null
            if (runCatching { point(key) }.isFailure) return null
            return Computer(id, Paths.percentDecode(n).filter { it.code >= 32 }.trim().take(60), key, secret, now)
        }
    }
}

/**
 * Which folders are locked, and the keys; kept encrypted on the phone. What it says is what counts: a folder it
 * knows as locked is never written to in plain text, whatever the server shows. Folders are named with their
 * notes folder: "Notes/Private".
 */
class LockBook(text: String?, private val save: (String) -> Unit) {
    private class Entry(val salt: ByteArray, val master: Int, var settled: Boolean, var unlocking: Boolean)

    private val masters = ArrayList<ByteArray>()
    private val entries = LinkedHashMap<String, Entry>()
    /** Locked with a key this phone does not have. */
    private val foreign = LinkedHashSet<String>()
    /** Every salt met: what was encrypted before is still read, as in the trash. */
    private val salts = LinkedHashSet<String>()
    private val paired = LinkedHashMap<String, Computer>()
    private val leaving = LinkedHashMap<String, Computer>()
    private val derived = HashMap<String, FolderKey>()
    private var ready = false

    /** Grows with each change the computers are to be told of. */
    var version = 0
        @Synchronized get
        private set

    /** Whether the user has seen the recovery key. */
    var noted = false
        @Synchronized get
        @Synchronized set(value) { field = value; store() }

    /** Whether the paired computers are to be told of a change. */
    var untold = false
        @Synchronized get
        private set

    init {
        if (text != null) {
            val o = JSONObject(text)
            fun strings(name: String) = o.optJSONArray(name)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            strings("masters").forEach { masters.add(B64u.decode(it)!!) }
            strings("foreign").forEach { foreign.add(it) }
            strings("salts").forEach { salts.add(it) }
            o.getJSONObject("folders").let { f ->
                f.keys().forEach { name ->
                    val e = f.getJSONObject(name)
                    entries[name] = Entry(B64u.decode(e.getString("salt"))!!, e.getInt("master"), e.optBoolean("settled"), e.optBoolean("unlocking"))
                }
            }
            fun computers(name: String, into: MutableMap<String, Computer>) = o.optJSONObject(name)?.let { all ->
                all.keys().forEach { id ->
                    val c = all.getJSONObject(id)
                    into[id] = Computer(id, c.getString("name"), B64u.decode(c.getString("key"))!!, B64u.decode(c.getString("secret"))!!, c.getLong("since"))
                }
            }
            computers("computers", paired)
            computers("leaving", leaving)
            noted = o.optBoolean("noted")
            untold = o.optBoolean("untold")
        }
        ready = true
    }

    private fun store() {
        if (!ready) return
        val folders = JSONObject()
        entries.forEach { (name, e) -> folders.put(name, JSONObject().put("salt", B64u.encode(e.salt)).put("master", e.master).put("settled", e.settled).put("unlocking", e.unlocking)) }
        fun computers(all: Map<String, Computer>) = JSONObject().also { o ->
            all.values.forEach { c -> o.put(c.id, JSONObject().put("name", c.name).put("key", B64u.encode(c.publicKey)).put("secret", B64u.encode(c.secret)).put("since", c.since)) }
        }
        save(
            JSONObject().put("masters", JSONArray(masters.map { B64u.encode(it) })).put("folders", folders)
                .put("foreign", JSONArray(foreign.toList())).put("salts", JSONArray(salts.toList()))
                .put("computers", computers(paired)).put("leaving", computers(leaving))
                .put("noted", noted).put("untold", untold).toString(),
        )
    }

    private fun key(salt: ByteArray, master: ByteArray): FolderKey =
        derived.getOrPut(B64u.encode(master) + B64u.encode(salt)) { FolderKey.of(master, salt) }

    /** The key for this salt, when [id] is the one it gives. */
    @Synchronized fun find(salt: ByteArray, id: String): FolderKey? = masters.map { key(salt, it) }.firstOrNull { it.id == id }

    /** The key of a locked folder; null for one that is not. */
    @Synchronized fun key(folder: String): FolderKey? = entries[folder]?.let { key(it.salt, masters[it.master]) }

    @Synchronized fun isForeign(folder: String) = folder in foreign
    @Synchronized fun isUnlocking(folder: String) = entries[folder]?.unlocking == true
    /** The folders in [root] that are locked and those locked for this phone too. */
    @Synchronized fun locked(root: String) = entries.keys.filter { Paths.parent(it) == root }.map { Paths.name(it) }.toSet()
    @Synchronized fun foreign(root: String) = foreign.filter { Paths.parent(it) == root }.map { Paths.name(it) }.toSet()
    @Synchronized fun unlocking(root: String) = entries.filter { it.value.unlocking && Paths.parent(it.key) == root }.keys.map { Paths.name(it) }
    /** Whether something locked here may still be readable on the server. */
    @Synchronized fun unsettled(root: String) = entries.any { !it.value.settled && Paths.parent(it.key) == root }

    @get:Synchronized val isEmpty get() = masters.isEmpty()

    @Synchronized fun recoveryKeys(): List<String> = masters.map { RecoveryKey.show(it) }

    /** False when nothing locked here opens with it, among [markers] that this phone cannot read. */
    @Synchronized fun recover(master: ByteArray, markers: Collection<Marker>): Boolean {
        if (masters.any { it.contentEquals(master) }) return true
        if (markers.none { FolderKey.of(master, it.salt).id == it.id }) return false
        masters.add(master)
        store()
        return true
    }

    @Synchronized fun lock(folder: String) {
        if (folder in entries) {
            entries.getValue(folder).unlocking = false
            entries.getValue(folder).settled = false
            return changed()
        }
        if (masters.isEmpty()) {
            masters.add(random(32))
            noted = false
        }
        val times = salts.mapNotNull { B64u.decode(it) }.maxOfOrNull { ByteBuffer.wrap(it).int } ?: 0
        set(folder, FolderKey.salt(times + 1), 0)
    }

    private fun set(folder: String, salt: ByteArray, master: Int) {
        entries[folder] = Entry(salt, master, settled = false, unlocking = false)
        salts.add(B64u.encode(salt))
        foreign.remove(folder)
        changed()
    }

    private fun changed() {
        tell()
        store()
    }

    private fun tell() {
        version++
        if (paired.isNotEmpty() || leaving.isNotEmpty()) untold = true
    }

    /** Locked with a key this phone has. */
    @Synchronized fun adopt(folder: String, key: FolderKey) {
        if (entries[folder]?.salt?.contentEquals(key.salt) == true && folder !in foreign) return
        set(folder, key.salt, masters.indexOfFirst { key(key.salt, it).id == key.id })
    }

    @Synchronized fun unlock(folder: String) {
        entries[folder]?.unlocking = true
        store()
    }

    @Synchronized fun settled(folder: String) {
        val entry = entries[folder] ?: return
        if (entry.settled) return
        entry.settled = true
        store()
    }

    /** It is locked no more. */
    @Synchronized fun drop(folder: String) {
        if (entries.remove(folder) != null) changed()
    }

    @Synchronized fun foreign(folder: String, is_: Boolean) {
        if (if (is_) foreign.add(folder) else foreign.remove(folder)) store()
    }

    /** [folder] is to be at [to], or is there already: both are locked until the server has it at [to]. */
    @Synchronized fun copy(folder: String, to: String) {
        val entry = entries[folder] ?: return
        entries[to] = Entry(entry.salt, entry.master, entry.settled, entry.unlocking)
        changed()
    }

    /** Every key known, for what lies in the trash or was encrypted before. */
    @Synchronized fun keys(): List<FolderKey> = salts.mapNotNull { B64u.decode(it) }.flatMap { s -> masters.map { key(s, it) } }

    /** [path], in the notes folder [root], as the server may see it: nothing of a locked folder but its own name. */
    @Synchronized fun hide(root: String, path: String): String {
        val key = key("$root/${path.substringBefore('/')}") ?: return path
        return path.split('/').mapIndexed { i, name -> if (i == 0) name else runCatching { key.sealName(name) }.getOrDefault("too long") }.joinToString("/")
    }

    /** The reverse, with any key known; a name that none opens stays as it is. */
    fun show(path: String): String {
        if (FolderKey.EXTENSION !in path) return path
        val keys = keys()
        return path.split('/').joinToString("/") { name -> keys.firstNotNullOfOrNull { it.openName(name) } ?: name }
    }

    /** The computers are to be told again, as after a change of the notes folder. */
    @Synchronized fun retell() = changed()

    @Synchronized fun pair(computer: Computer) {
        leaving.remove(computer.id)
        paired[computer.id] = computer
        changed()
    }

    @Synchronized fun unpair(id: String) {
        paired.remove(id)?.let { leaving[id] = it }
        changed()
    }

    @get:Synchronized val computers: List<Computer> get() = paired.values.toList()

    /** What each computer is to read, by its id; for the notes folder [root]. */
    @Synchronized fun messages(root: String): Map<String, ByteArray> {
        val folders = JSONObject()
        entries.filter { !it.value.unlocking && Paths.parent(it.key) == root }.keys.forEach { folder ->
            val key = key(folder)!!
            folders.put(Paths.name(folder), JSONObject().put("id", key.id).put("key", B64u.encode(key.key)))
        }
        val says = JSONObject().put("notes", root).put("folders", folders).toString()
        return paired.mapValues { it.value.seal(says) } + leaving.mapValues { it.value.seal(JSONObject().put("unpaired", true).toString()) }
    }

    /** The computers [ids] were told what was so at [version]: when something changed since, they are told again. */
    @Synchronized fun told(ids: Set<String>, version: Int) {
        if (version == this.version) {
            leaving.keys.removeAll(ids)
            untold = false
        }
        store()
    }
}

/** The file that says a folder is locked, readable by all: it holds nothing secret. */
class Marker(val salt: ByteArray, val id: String, val unlocked: String?) {
    companion object {
        const val NAME = "lilypad-locked.json"

        fun of(key: FolderKey, unlocked: Boolean = false): ByteArray = JSONObject().put("v", 1).put("salt", B64u.encode(key.salt)).put("id", key.id).also {
            if (unlocked) it.put("unlocked", key.unlocked)
        }.put("about", "Encrypted by LilyPad Notes. Keep this file: without it the notes of this folder are harder to recover.").toString().toByteArray()

        /** Null when it cannot be understood. */
        fun parse(data: ByteArray): Marker? = runCatching {
            val o = JSONObject(String(data))
            if (o.getInt("v") != 1) null
            else Marker(B64u.decode(o.getString("salt"))!!.also { require(it.size == 16) }, o.getString("id"), o.optString("unlocked").ifEmpty { null })
        }.getOrNull()
    }
}

/** The folder is locked with a key this phone does not have: nothing is read nor written there. */
class LockedAway(folder: String) : IOException("locked with another key: $folder")

/**
 * The notes folder [root] with its locked folders shown in plain text: names and contents are encrypted on their
 * way to [inner] and decrypted on their way back. Only folders at the top of the notes folder can be locked.
 *
 * Files found readable in a locked folder (it was just locked, or a computer put them there) are encrypted when
 * the folder is listed, and only then moved to the trash.
 */
class LockedNotes(
    private val inner: NotesServer,
    private val root: String,
    private val book: LockBook,
    /** When false the server is only read: readable files stay as they are. */
    private val writable: () -> Boolean = { true },
    private val failure: (Exception) -> Unit = {},
) : NotesServer {
    /** Files that stay readable in a locked folder: too large, or their name too long. */
    val leftReadable: Int get() = left.get()
    private val left = AtomicInteger()

    /** In plain text on the server, and shown as such: only when it cannot be written. */
    private val plain: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun top(path: String) = path.substringBefore('/')
    private fun entry(path: String) = "$root/${top(path)}"

    private fun key(path: String): FolderKey? {
        if (book.isForeign(entry(path))) throw LockedAway(top(path))
        return book.key(entry(path))
    }

    /** Where [path] is on the server. */
    fun real(path: String): String {
        if (path.isEmpty()) return path
        val key = key(path)
        if (key == null || '/' !in path || path in plain) return path
        return (listOf(top(path)) + path.split('/').drop(1).map { key.sealName(it) }).joinToString("/")
    }

    override fun list(folder: String): List<Remote> {
        if (folder.isEmpty()) return inner.list("")
        val first = folder == top(folder)
        val children = if (first) inner.list(folder) else null
        if (children != null && !recognise(folder, children)) return emptyList()
        val key = key(folder) ?: return children?.filter { it.name != Marker.NAME } ?: inner.list(folder)
        val at = real(folder)
        var there = children ?: inner.list(at)
        val strays = there.filter { stray(it, key) }
        if (writable()) {
            for (s in strays) recode(at, s, sourceKey(s.name), at, key)
            if (strays.isNotEmpty()) there = inner.list(at)
            // Its folders were done with it.
            if (first) book.settled(entry(folder))
        }
        return there.mapNotNull { r ->
            val name = key.openName(r.name)
            when {
                name != null -> Remote(name, r.tag, r.isFolder, r.modified)
                writable() || !stray(r, key) || r.name.endsWith(FolderKey.EXTENSION) -> null
                else -> {
                    plain.add(Paths.join(folder, r.name))
                    r
                }
            }
        }
    }

    /** Hidden files are nobody's notes: they are left alone. */
    private fun stray(r: Remote, key: FolderKey) = r.name != Marker.NAME && !Paths.isHidden(r.name) && Paths.isSafeName(r.name) &&
        key.openName(r.name) == null && (!r.name.endsWith(FolderKey.EXTENSION) || sourceKey(r.name) != null)

    /** The former key a name was encrypted with; null for a readable one. */
    private fun sourceKey(name: String) = if (name.endsWith(FolderKey.EXTENSION)) book.keys().firstOrNull { it.openName(name) != null } else null

    /** Brings what the server's marker says and what the phone knows together. False: not to be read here. */
    private fun recognise(folder: String, children: List<Remote>): Boolean {
        val name = entry(folder)
        val known = book.key(name)
        val marker = if (children.none { it.name == Marker.NAME && !it.isFolder }) null else Marker.parse(inner.get("$folder/${Marker.NAME}")) ?: Marker(ByteArray(16), "", null)
        if (marker == null) {
            book.foreign(name, false)
            if (known != null) mark(folder, known, children)
            return true
        }
        val key = book.find(marker.salt, marker.id)
        // An older marker is not believed: put back by the server, it would undo a later locking.
        val current = known == null || key != null && key.times >= known.times
        if (marker.unlocked != null) {
            if (known != null && key != null && current && MessageDigest.isEqual(key.unlocked.toByteArray(), marker.unlocked.toByteArray())) {
                book.drop(name)
            } else if (known != null) {
                mark(folder, known, children)
            }
            book.foreign(name, false)
            return true
        }
        return when {
            key != null && current -> {
                book.adopt(name, key)
                true
            }
            key != null || marker.id.isEmpty() && known != null -> {
                mark(folder, known!!, children)
                book.foreign(name, false)
                true
            }
            else -> {
                book.foreign(name, true)
                false
            }
        }
    }

    private fun mark(folder: String, key: FolderKey, children: List<Remote>) {
        if (writable()) inner.put("$folder/${Marker.NAME}", Marker.of(key), children.firstOrNull { it.name == Marker.NAME }?.tag)
    }

    /**
     * [item] of the server's folder [from], read with [source], is written to [to] with [target] (null: in plain
     * text), then moved to the trash. Interrupted, it can be done again. False when something stays.
     */
    private fun recode(from: String, item: Remote, source: FolderKey?, to: String, target: FolderKey?): Boolean {
        val path = Paths.join(from, item.name)
        val name = source?.openName(item.name) ?: item.name
        fun sealed(name: String) = target?.sealName(name) ?: name
        try {
            if (item.isFolder) {
                val into = Paths.join(to, sealed(name))
                inner.mkdir(into)
                var all = true
                for (child in inner.list(path)) {
                    val key = if (target == null) source else sourceKey(child.name)
                    val mine = if (target == null) source?.openName(child.name) != null else stray(child, target)
                    if (!mine || !recode(path, child, key, into, target)) all = false
                }
                if (all) inner.trash(path)
                return all
            }
            val data = inner.get(path).let { source?.open(it) ?: it }
            val refused = HashSet<String>()
            while (true) {
                val free = Names.free(name) { it in refused }
                val into = Paths.join(to, sealed(free))
                try {
                    inner.put(into, target?.seal(data) ?: data, null)
                    break
                } catch (e: Changed) {
                    // Done before an interruption, or another file of that name.
                    if (inner.get(into).let { target?.open(it) ?: it }.contentEquals(data)) break
                    refused.add(free)
                }
            }
            inner.trash(path)
            return true
        } catch (e: IOException) {
            if (e !is TooLarge && e !is NameTooLong) throw e
            left.incrementAndGet()
            failure(e)
            return false
        }
    }

    /**
     * Puts a folder back in plain text. False when a file is too large: it is then to be locked again. Interrupted
     * by a failure, it is to be called again before anything else is done with the folder.
     */
    fun unlock(folder: String): Boolean {
        val key = key(folder) ?: return true
        val children = inner.list(folder)
        for (child in children) if (key.openName(child.name) != null) recode(folder, child, key, folder, null)
        if (leftReadable > 0) return false
        if (children.isNotEmpty()) inner.put("$folder/${Marker.NAME}", Marker.of(key, unlocked = true), children.firstOrNull { it.name == Marker.NAME }?.tag)
        book.drop(entry(folder))
        return true
    }

    override fun get(path: String): ByteArray {
        val data = inner.get(real(path))
        return if ('/' !in path || path in plain) data else key(path)?.open(data) ?: data
    }

    override fun put(path: String, data: ByteArray, tag: String?): String? =
        inner.put(real(path), if ('/' !in path) data else key(path)?.seal(data) ?: data, tag)

    override fun mkdir(folder: String) {
        inner.mkdir(real(folder))
        val key = key(folder)
        if (key != null && folder == top(folder)) recognise(folder, inner.list(folder))
    }

    override fun whole(from: String, to: String): Boolean {
        val a = key(from)
        val b = key(to)
        // A locked folder keeps its key under another name, but is never inside another folder.
        if ('/' !in from && a != null) return '/' !in to && b?.id == a.id
        return a?.id == b?.id
    }

    override fun move(from: String, to: String) {
        if (!whole(from, to)) throw IOException("not in one go")
        inner.move(real(from), real(to))
        if ('/' !in from && key(from) != null) book.drop(entry(from))
    }

    /** A locked folder that goes to the trash stays locked, should one of that name be made again. */
    override fun trash(path: String) = inner.trash(real(path))
}
