package app.omibolite.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CropSpecTest {

    @Test fun defaultIsCentredSquare() {
        assertEquals(PixelRect(420, 0, 1080), CropSpec().toPixels(1920, 1080))
        assertEquals(PixelRect(0, 420, 1080), CropSpec().toPixels(1080, 1920))
    }

    @Test fun clampsInsideSource() {
        val r = CropSpec(centerX = 0f, centerY = 1f, sideFraction = 0.5f).toPixels(1000, 800)
        assertEquals(PixelRect(0, 400, 400), r)
    }

    @Test fun resolutionIndependent() {
        val c = CropSpec(0.3f, 0.6f, 0.4f).clamped(4000, 3000)
        val big = c.toPixels(4000, 3000)
        val small = c.toPixels(400, 300)
        assertTrue(kotlin.math.abs(big.left / 10 - small.left) <= 1)
        assertTrue(kotlin.math.abs(big.side / 10 - small.side) <= 1)
    }

    @Test fun naming() {
        val n = MediaNaming.imageName(now = 1733241234567, random = Random(1))
        assertTrue(n, Regex("image_[a-z]{5}1733241234567\\.jpg").matches(n))
        assertTrue(Regex("video_[a-z]{5}\\d+\\.avi").matches(MediaNaming.videoName()))
    }
}
