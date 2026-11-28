package com.privatefix.app.features.storage

import android.graphics.Bitmap
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.privatefix.app.core.utils.ExifGpsInspector
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Verifies the read-only EXIF/GPS review used by Storage Care. The inspector must never
 * edit the image and must distinguish "no GPS tags" from "not a readable image".
 */
@RunWith(AndroidJUnit4::class)
class StorageExifInspectionTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = mutableListOf<File>()

    @After
    fun tearDown() {
        files.forEach(File::delete)
    }

    @Test
    fun gpsTaggedJpegIsReportedAsGpsTagged() {
        val file = jpeg("gps-tagged.jpg")
        val exif = ExifInterface(file.absolutePath)
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "35/1,41/1,12/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "139/1,41/1,30/1")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
        exif.saveAttributes()

        assertEquals(true, ExifGpsInspector.hasGpsCoordinates(file.inputStream()))
    }

    @Test
    fun imageWithoutGpsTagsIsReadableAndNotFlagged() {
        val file = jpeg("no-gps.jpg")

        assertEquals(false, ExifGpsInspector.hasGpsCoordinates(file.inputStream()))
    }

    @Test
    fun uninspectableBytesAreReportedAsUnreadable() {
        assertNull(
            ExifGpsInspector.hasGpsCoordinates(
                ByteArrayInputStream("not an image".toByteArray()),
            ),
        )
    }

    @Test
    fun inspectionDoesNotModifyTheImage() {
        val file = jpeg("unchanged.jpg")
        val before = file.readBytes()

        assertTrue(ExifGpsInspector.hasGpsCoordinates(file.inputStream()) != null)

        assertTrue(before.contentEquals(file.readBytes()))
    }

    private fun jpeg(name: String): File {
        val file = File(context.cacheDir, name)
        files += file
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
        }
        bitmap.recycle()
        return file
    }
}
