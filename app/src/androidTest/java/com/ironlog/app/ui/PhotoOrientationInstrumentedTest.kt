package com.ironlog.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ironlog.app.ui.screens.body.orientedPhotoBitmap
import com.ironlog.app.ui.screens.body.compressAndSavePhoto
import com.ironlog.app.data.photos.ProgressPhotoStorage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PhotoOrientationInstrumentedTest {
    @Test fun allEightOrientationsPreserveTheExpectedPixelArrangement() {
        val source = Bitmap.createBitmap(2, 3, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), 0xffffff00.toInt(), 0xffff00ff.toInt(), 0xff00ffff.toInt())
        source.setPixels(colors, 0, 2, 0, 0, 2, 3)
        val expected = listOf(listOf(0,1,2,3,4,5), listOf(1,0,3,2,5,4), listOf(5,4,3,2,1,0), listOf(4,5,2,3,0,1),
            listOf(0,2,4,1,3,5), listOf(4,2,0,5,3,1), listOf(5,3,1,4,2,0), listOf(1,3,5,0,2,4))
        try {
            (1..8).forEach { orientation ->
                val output = orientedPhotoBitmap(source, orientation)
                val width = if (orientation >= 5) 3 else 2
                assertEquals(width, output.width); assertEquals(if (orientation >= 5) 2 else 3, output.height)
                val actual = IntArray(6); output.getPixels(actual, 0, width, 0, 0, output.width, output.height)
                assertArrayEquals("EXIF $orientation", expected[orientation - 1].map { colors[it] }.toIntArray(), actual)
                if (output !== source) output.recycle()
            }
        } finally { source.recycle() }
    }

    @Test fun realExifJpegIsOrientedBeforePrivateCompression(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName.endsWith(".debug"))
        val input = File(context.cacheDir, "qa-exif-${UUID.randomUUID()}.jpg")
        var result: Uri? = null
        try {
            val bitmap = Bitmap.createBitmap(16, 24, Bitmap.Config.ARGB_8888)
            input.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) }; bitmap.recycle()
            ExifInterface(input.absolutePath).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
            result = compressAndSavePhoto(context, Uri.fromFile(input), 100, 90)
            assertNotNull(result)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(requireNotNull(result))!!.use { BitmapFactory.decodeStream(it, null, bounds) }
            assertEquals(24, bounds.outWidth); assertEquals(16, bounds.outHeight)
            context.contentResolver.openInputStream(requireNotNull(result))!!.use {
                assertEquals(ExifInterface.ORIENTATION_NORMAL, ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
            }
        } finally {
            input.delete()
            result?.let { ProgressPhotoStorage(context.filesDir, "${context.packageName}.fileprovider").deleteOwnedReference(it.toString()) }
        }
    }
}
