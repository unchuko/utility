package app.unchuko.music

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ArtworkTintTest {
    @Test
    fun returnsThreeColors() {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.RED) }
        val stops = ArtworkTint.from(bitmap)
        assertEquals(3, stops.size)
        assertEquals(ArtworkTint.FLOOR, stops[2])
    }
}
