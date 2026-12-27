package io.github.vipemee.lilypad.core

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * Removes what a picture says about itself (place, date, camera) without encoding it again, so that the image
 * is unchanged. Only its orientation is written back.
 */
object Photos {
    enum class Kind {
        JPEG, PNG, WEBP,
        /** GIF, BMP and SVG: no place where a camera records its position. */
        PLAIN,
        /** HEIC and the like: to be encoded again, which leaves the rest behind. */
        OTHER,
    }

    private val PNG_HEAD = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
    private val PNG_KEPT = setOf("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "cHRM", "gAMA", "iCCP", "sBIT", "sRGB", "bKGD", "pHYs", "sPLT", "hIST", "acTL", "fcTL", "fdAT", "cICP")
    private val WEBP_KEPT = setOf("VP8 ", "VP8L", "VP8X", "ALPH", "ANIM", "ANMF", "ICCP")

    private fun ByteArray.u8(at: Int) = this[at].toInt() and 0xff
    private fun ByteArray.text(at: Int, what: String) = at + what.length <= size && what.indices.all { this[at + it] == what[it].code.toByte() }
    private fun ByteArray.name(at: Int) = String(this, at, 4, Charsets.ISO_8859_1)
    private fun ByteArray.number(at: Int, count: Int, little: Boolean): Long {
        var n = 0L
        for (i in 0 until count) n = n shl 8 or u8(at + if (little) count - 1 - i else i).toLong()
        return n
    }

    fun kind(data: ByteArray): Kind = when {
        data.size > 3 && data.u8(0) == 0xff && data.u8(1) == 0xd8 && data.u8(2) == 0xff -> Kind.JPEG
        data.size > 8 && data.copyOf(8).contentEquals(PNG_HEAD) -> Kind.PNG
        data.text(0, "RIFF") && data.text(8, "WEBP") -> Kind.WEBP
        data.text(0, "GIF8") || data.text(0, "BM") -> Kind.PLAIN
        String(data, 0, minOf(data.size, 512), Charsets.UTF_8).removePrefix("\uFEFF").trimStart().let { it.startsWith("<svg") || it.startsWith("<?xml") } -> Kind.PLAIN
        else -> Kind.OTHER
    }

    /** The picture without its descriptive data; null when it cannot be done safely (damaged, or [Kind.OTHER]). */
    fun clean(data: ByteArray): ByteArray? = try {
        when (kind(data)) {
            Kind.JPEG -> jpeg(data)
            Kind.PNG -> png(data)
            Kind.WEBP -> webp(data)
            Kind.PLAIN -> data
            Kind.OTHER -> null
        }
    } catch (e: IndexOutOfBoundsException) {
        null
    }

    /** How the picture is to be turned for display, as in Exif: 1 (as is) to 8. */
    fun orientation(data: ByteArray): Int = try {
        var found = 1
        if (kind(data) == Kind.JPEG) {
            var at = 2
            while (at + 4 <= data.size && data.u8(at) == 0xff && data.u8(at + 1) != 0xda) {
                val length = data.number(at + 2, 2, false).toInt()
                if (data.u8(at + 1) == 0xe1 && data.text(at + 4, "Exif\u0000\u0000")) {
                    found = tiffOrientation(data.copyOfRange(at + 10, minOf(data.size, at + 2 + length)))
                    break
                }
                at += 2 + length
            }
        }
        found
    } catch (e: IndexOutOfBoundsException) {
        1
    }

    private fun tiffOrientation(tiff: ByteArray): Int = try {
        val little = tiff.text(0, "II")
        val directory = tiff.number(4, 4, little).toInt()
        val count = tiff.number(directory, 2, little).toInt()
        var found = 1
        for (i in 0 until count) {
            val entry = directory + 2 + 12 * i
            if (tiff.number(entry, 2, little) == 0x112L) found = tiff.number(entry + 8, 2, little).toInt()
        }
        found.takeIf { it in 1..8 } ?: 1
    } catch (e: IndexOutOfBoundsException) {
        1
    }

    /** A description holding nothing but the orientation. */
    private fun tiff(orientation: Int) = byteArrayOf(
        'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8,
        0, 1, // one entry
        1, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation.toByte(), 0, 0,
        0, 0, 0, 0, // no other directory
    )

    private fun jpeg(data: ByteArray): ByteArray? {
        val head = ByteArrayOutputStream()
        val body = ByteArrayOutputStream()
        var orientation = 1
        var scanned = false
        var at = 2
        while (at < data.size) {
            if (data.u8(at) != 0xff) return null
            while (data.u8(at + 1) == 0xff) at++
            val marker = data.u8(at + 1)
            if (marker == 0xd9) break // what follows the image (a video, other pictures) is left out
            if (marker == 0x01 || marker in 0xd0..0xd7) {
                body.write(data, at, 2)
                at += 2
                continue
            }
            val length = data.number(at + 2, 2, false).toInt()
            val end = at + 2 + length
            if (length < 2 || end > data.size) return null
            val keep = when (marker) {
                0xe0 -> data.text(at + 4, "JFIF\u0000")
                0xe1 -> {
                    if (data.text(at + 4, "Exif\u0000\u0000")) orientation = tiffOrientation(data.copyOfRange(at + 10, end))
                    false
                }
                0xe2 -> data.text(at + 4, "ICC_PROFILE\u0000")
                0xee -> data.text(at + 4, "Adobe")
                in 0xe3..0xef, 0xfe -> false
                else -> true
            }
            if (keep) (if (marker == 0xe0) head else body).write(data, at, end - at)
            at = end
            if (marker == 0xda) {
                scanned = true
                // The compressed image goes on until a marker that is not part of it.
                var next = at
                while (next + 1 < data.size) {
                    if (data.u8(next) == 0xff) {
                        val m = data.u8(next + 1)
                        if (m != 0 && m != 0xff && m !in 0xd0..0xd7) break
                    }
                    next++
                }
                if (next + 1 >= data.size) next = data.size
                body.write(data, at, next - at)
                at = next
            }
        }
        if (!scanned) return null
        val out = ByteArrayOutputStream()
        out.write(0xff)
        out.write(0xd8)
        out.write(head.toByteArray())
        if (orientation != 1) {
            val exif = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff(orientation)
            out.write(byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, (exif.size + 2).toByte()))
            out.write(exif)
        }
        out.write(body.toByteArray())
        out.write(0xff)
        out.write(0xd9)
        return out.toByteArray()
    }

    private fun bytes(n: Long, little: Boolean) = ByteArray(4) { (n shr 8 * if (little) it else 3 - it).toByte() }

    private fun png(data: ByteArray): ByteArray? {
        val chunks = ArrayList<Pair<String, ByteArray>>()
        var orientation = 1
        var at = 8
        while (at + 12 <= data.size) {
            val length = data.number(at, 4, false)
            if (length > data.size - at - 12) return null
            val name = data.name(at + 4)
            val end = at + 12 + length.toInt()
            if (name == "eXIf") orientation = tiffOrientation(data.copyOfRange(at + 8, end - 4))
            if (name in PNG_KEPT) chunks.add(name to data.copyOfRange(at, end))
            at = end
            if (name == "IEND") break
        }
        if (chunks.lastOrNull()?.first != "IEND") return null
        val out = ByteArrayOutputStream()
        out.write(PNG_HEAD)
        var turned = orientation == 1
        for ((name, chunk) in chunks) {
            if (name == "IDAT" && !turned) {
                val typed = "eXIf".toByteArray() + tiff(orientation)
                val crc = CRC32().apply { update(typed) }.value
                out.write(bytes(typed.size - 4L, false))
                out.write(typed)
                out.write(bytes(crc, false))
                turned = true
            }
            out.write(chunk)
        }
        return out.toByteArray()
    }

    private fun webp(data: ByteArray): ByteArray? {
        val chunks = ArrayList<Pair<String, ByteArray>>()
        var orientation = 1
        val total = minOf(data.size.toLong(), 8 + data.number(4, 4, true)).toInt()
        var at = 12
        while (at + 8 <= total) {
            val name = data.name(at)
            val length = data.number(at + 4, 4, true)
            if (length > total - at - 8) return null
            val end = at + 8 + length.toInt()
            if (name == "EXIF") {
                val start = if (data.text(at + 8, "Exif\u0000\u0000")) at + 14 else at + 8
                orientation = tiffOrientation(data.copyOfRange(start, end))
            }
            if (name in WEBP_KEPT) chunks.add(name to data.copyOfRange(at + 8, end))
            at = end + (length.toInt() and 1)
        }
        if (chunks.isEmpty()) return null
        val extended = chunks.any { it.first == "VP8X" }
        chunks.firstOrNull { it.first == "VP8X" }?.second?.let { flags ->
            // Bits saying that there is Exif or XMP.
            flags[0] = (flags[0].toInt() and 0x0c.inv()).toByte()
            if (orientation != 1) flags[0] = (flags[0].toInt() or 0x08).toByte()
        }
        if (orientation != 1 && extended) chunks.add("EXIF" to tiff(orientation))
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray())
        for ((name, content) in chunks) {
            body.write(name.toByteArray(Charsets.ISO_8859_1))
            body.write(bytes(content.size.toLong(), true))
            body.write(content)
            if (content.size and 1 == 1) body.write(0)
        }
        return "RIFF".toByteArray() + bytes(body.size().toLong(), true) + body.toByteArray()
    }
}

/** The question before many deletions: from [FEW] files, and above the chosen share of them. */
object Removals {
    const val FEW = 3

    fun ask(going: Int, all: Int, percent: Int): Boolean = going >= FEW && going * 100 > all * percent
}
