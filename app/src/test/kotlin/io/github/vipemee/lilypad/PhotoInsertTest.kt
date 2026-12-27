package io.github.vipemee.lilypad

import io.github.vipemee.lilypad.core.Photos
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PhotoInsertTest {
    /** A JPEG's skeleton: Exif saying "turned a quarter" followed by a position, then the image. */
    private val photo: ByteArray = run {
        val exif = "Exif\u0000\u0000".toByteArray() + byteArrayOf(
            0x4d, 0x4d, 0, 42, 0, 0, 0, 8, 0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, 6, 0, 0, 0, 0, 0, 0,
        ) + "GPS-PLACE".toByteArray()
        byteArrayOf(-1, -40, -1, -31, 0, (exif.size + 2).toByte()) + exif + byteArrayOf(-1, -38, 0, 2, 1, 2, 3, -1, -39)
    }

    @Test fun anInsertedPhotoCarriesNoPlaceAndKeepsItsOrientation() {
        signInAndSync()
        val app = testApp
        val original = photo.copyOf()
        val screen = Robolectric.buildActivity(EditActivity::class.java, EditActivity.intent(app, "Welcome.md")).setup().get()
        settle()
        screen.addImage("IMG_1.jpg", photo)
        settle()
        val saved = app.library.current("resources/IMG_1.jpg")!!
        assertFalse("GPS" in String(saved, Charsets.ISO_8859_1))
        assertEquals(6, Photos.orientation(saved))
        assertArrayEquals("what was given is not changed", original, photo)

        // A damaged photo cannot be cleaned: it is not inserted rather than inserted with its place.
        screen.addImage("IMG_2.jpg", photo.copyOf(30))
        settle()
        assertNull(app.library.items["resources/IMG_2.jpg"])
    }
}
