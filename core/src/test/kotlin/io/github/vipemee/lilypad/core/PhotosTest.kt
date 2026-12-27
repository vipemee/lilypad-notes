package io.github.vipemee.lilypad.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import javax.imageio.ImageIO

class PhotosTest {
    /** A real picture, not square and not uniform. */
    private fun picture(format: String): ByteArray {
        val image = BufferedImage(40, 24, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 24) image.setRGB(x, y, x * 6 shl 16 or (y * 10 shl 8))
        return ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()
    }

    private fun pixels(data: ByteArray): List<Int> {
        val image = ImageIO.read(ByteArrayInputStream(data))!!
        return listOf(image.width, image.height) + (0 until image.width).flatMap { x -> (0 until image.height).map { y -> image.getRGB(x, y) } }
    }

    /** Exif as a phone writes it, little-endian: orientation, then a position. */
    private fun exif(orientation: Int) = byteArrayOf(
        0x49, 0x49, 42, 0, 8, 0, 0, 0,
        2, 0,
        0x12, 1, 3, 0, 1, 0, 0, 0, orientation.toByte(), 0, 0, 0,
        0x25, 0x88.toByte(), 4, 0, 1, 0, 0, 0, 38, 0, 0, 0,
        0, 0, 0, 0,
    ) + "GPS-PLACE-48.85N".toByteArray()

    private fun segment(marker: Int, content: ByteArray) =
        byteArrayOf(0xff.toByte(), marker.toByte(), ((content.size + 2) shr 8).toByte(), (content.size + 2).toByte()) + content

    private fun text(data: ByteArray) = String(data, Charsets.ISO_8859_1)

    @Test fun aJpegLosesItsPlaceAndKeepsItsImageAndOrientation() {
        val plain = picture("jpg")
        val app = segment(0xe1, "Exif\u0000\u0000".toByteArray() + exif(6)) +
            segment(0xe1, "http://ns.adobe.com/xap/1.0/\u0000<x>GPS-XMP</x>".toByteArray()) +
            segment(0xed, "Photoshop 3.0\u0000GPS-IPTC".toByteArray()) +
            segment(0xfe, "GPS-COMMENT".toByteArray())
        // A motion photo: a video with its own position follows the image.
        val taken = plain.copyOf(2) + app + plain.copyOfRange(2, plain.size) + "ftypmp4 GPS-VIDEO".toByteArray()
        assertEquals(6, Photos.orientation(taken))
        val clean = Photos.clean(taken)!!
        assertFalse(text(clean), "GPS" in text(clean))
        assertEquals("turned as before", 6, Photos.orientation(clean))
        assertEquals("the same pixels", pixels(plain), pixels(clean))
        assertArrayEquals("nothing more to remove", clean, Photos.clean(clean))
    }

    @Test fun anUprightJpegGetsNoExifAtAll() {
        val plain = picture("jpg")
        val taken = plain.copyOf(2) + segment(0xe1, "Exif\u0000\u0000".toByteArray() + exif(1)) + plain.copyOfRange(2, plain.size)
        val clean = Photos.clean(taken)!!
        assertFalse("Exif" in text(clean))
        assertEquals(1, Photos.orientation(clean))
        assertEquals(pixels(plain), pixels(clean))
    }

    private fun chunk(name: String, content: ByteArray): ByteArray {
        val typed = name.toByteArray() + content
        val crc = CRC32().apply { update(typed) }.value
        fun four(n: Long) = ByteArray(4) { (n shr 8 * (3 - it)).toByte() }
        return four(content.size.toLong()) + typed + four(crc)
    }

    @Test fun aPngLosesItsPlaceAndKeepsItsImageAndOrientation() {
        val plain = picture("png")
        val at = 8 + 25 // after the signature and the header
        val taken = plain.copyOf(at) + chunk("eXIf", exif(8)) + chunk("tEXt", "Comment\u0000GPS-TEXT".toByteArray()) + plain.copyOfRange(at, plain.size)
        val clean = Photos.clean(taken)!!
        assertFalse("GPS" in text(clean))
        assertTrue("eXIf" in text(clean))
        assertEquals(pixels(plain), pixels(clean))
    }

    @Test fun aWebpLosesItsPlace() {
        fun four(n: Int) = ByteArray(4) { (n shr 8 * it).toByte() }
        fun part(name: String, content: ByteArray) = name.toByteArray() + four(content.size) + content + ByteArray(content.size and 1)
        val body = "WEBP".toByteArray() + part("VP8X", byteArrayOf(0x0c, 0, 0, 0, 1, 0, 0, 1, 0, 0)) + part("VP8 ", byteArrayOf(1, 2, 3)) +
            part("EXIF", exif(3)) + part("XMP ", "GPS-XMP".toByteArray())
        val clean = Photos.clean("RIFF".toByteArray() + four(body.size) + body)!!
        assertFalse("GPS" in text(clean))
        assertEquals("orientation still announced", 0x08, clean[20].toInt())
        assertTrue("EXIF" in text(clean) && "VP8 " in text(clean))
        assertEquals(clean.size - 8, clean[4].toInt() and 0xff)
    }

    @Test fun whatCannotBeCleanedIsSaidSo() {
        assertEquals(Photos.Kind.OTHER, Photos.kind("\u0000\u0000\u0000\u0018ftypheic".toByteArray(Charsets.ISO_8859_1)))
        assertNull(Photos.clean("\u0000\u0000\u0000\u0018ftypheic".toByteArray(Charsets.ISO_8859_1)))
        assertNull("cut before the image", Photos.clean(picture("jpg").copyOf(20)))
        assertNotNull(Photos.clean("GIF89a...".toByteArray()))
        assertNotNull(Photos.clean("<svg/>".toByteArray()))
    }

    @Test fun manyDeletionsAreOnlyAskedAboutFromThree() {
        assertFalse(Removals.ask(1, 4, 20))
        assertFalse(Removals.ask(2, 2, 20))
        assertTrue(Removals.ask(3, 4, 20))
        assertFalse(Removals.ask(3, 100, 20))
        assertTrue(Removals.ask(21, 100, 20))
    }
}
