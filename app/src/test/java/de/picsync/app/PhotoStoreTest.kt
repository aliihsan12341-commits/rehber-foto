package de.picsync.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class PhotoStoreTest {
    private val store = PhotoStore(Files.createTempDirectory("photos").toFile())

    private fun picture(back: Int, x: Float) = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(back)
        c.drawCircle(x, 300f, 150f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(240, 200, 170) })
    }

    private fun jpeg(b: Bitmap, quality: Int) = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    private fun preview(b: Bitmap) = decodeScaled(jpeg(Bitmap.createScaledBitmap(b, 96, 96, true), 60), 1440)!!

    @Test fun tinyPreviewIsReplacedByStoredOriginal() {
        val original = picture(Color.rgb(40, 90, 160), 320f)
        store.save(1, jpeg(original, 90))
        assertEquals(640, store.best(1, preview(original), 1440).width)
    }

    @Test fun ownDifferentPhotoIsKept() {
        store.save(1, jpeg(picture(Color.rgb(40, 90, 160), 320f), 90))
        for (own in listOf(preview(picture(Color.rgb(150, 60, 40), 320f)), preview(picture(Color.rgb(40, 90, 160), 120f)))) {
            assertSame(own, store.best(1, own, 1440))
        }
    }

    @Test fun missingOrSmallerOriginalKeepsPhonePhoto() {
        val phone = picture(Color.GRAY, 320f)
        assertSame(phone, store.best(7, phone, 1440))
        store.save(7, jpeg(Bitmap.createScaledBitmap(phone, 200, 200, true), 90))
        assertSame(phone, store.best(7, phone, 1440))
    }
}
