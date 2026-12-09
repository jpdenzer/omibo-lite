package app.omibolite.media

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {

    private val size = PinDisplay.SIZE
    private val radius = size / 2.0

    /** Decodes like a phone camera looking at the pin: everything outside the circle is black bezel. */
    private fun scanThroughRoundScreen(qr: QrCode.Result.Ok): String {
        val px = qr.pixels.copyOf()
        for (y in 0 until size) for (x in 0 until size) {
            val dx = x + 0.5 - radius
            val dy = y + 0.5 - radius
            if (dx * dx + dy * dy > radius * radius) px[y * size + x] = QrCode.DARK
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, px)))
        return QRCodeReader().decode(bitmap, mapOf(DecodeHintType.TRY_HARDER to true)).text
    }

    private fun ok(text: String) = QrCode.render(text) as QrCode.Result.Ok

    @Test fun roundTripsThroughRoundScreen() {
        val qr = ok("https://github.com/jpdenzer/omibo-lite")
        assertEquals("https://github.com/jpdenzer/omibo-lite", scanThroughRoundScreen(qr))
    }

    @Test fun everyDarkModuleIsInsideTheCircle() {
        val qr = ok("https://example.com/some/fairly/long/path?with=query&and=more")
        for (y in 0 until size) for (x in 0 until size) {
            if (qr.pixels[y * size + x] != QrCode.DARK) continue
            val dx = x + 0.5 - radius
            val dy = y + 0.5 - radius
            assertTrue("dark pixel ($x,$y) outside circle", dx * dx + dy * dy <= radius * radius)
        }
    }

    @Test fun shortUrlGetsLargeModules() {
        val qr = ok("example.com")
        assertEquals("https://example.com", qr.text)
        assertTrue("modulePx=${qr.modulePx}", qr.modulePx >= 8)
        assertTrue(!qr.hardToScan)
    }

    @Test fun longTextStillDecodesButIsFlagged() {
        val text = "https://example.com/" + "a".repeat(180)
        val qr = ok(text)
        assertTrue(qr.hardToScan)
        assertTrue(qr.modulePx >= QrCode.MIN_MODULE_PX)
        assertEquals(text, scanThroughRoundScreen(qr))
    }

    @Test fun unicodeRoundTrips() {
        val text = "Hola, café ☕ 你好"
        assertEquals(text, scanThroughRoundScreen(ok(text)))
    }

    @Test fun tooLongAndEmpty() {
        assertEquals(QrCode.Result.Empty, QrCode.render("   "))
        assertEquals(QrCode.Result.TooLong, QrCode.render("x".repeat(QrCode.MAX_CHARS + 1)))
        // Fits the character cap but would need modules smaller than MIN_MODULE_PX.
        assertEquals(QrCode.Result.TooLong, QrCode.render("https://example.com/" + "Z9".repeat(290)))
    }

    // ---- Caption band ----------------------------------------------------------

    private fun okCaption(text: String) = QrCode.render(text, withCaption = true) as QrCode.Result.Ok

    private fun insideCircle(x: Double, y: Double) =
        (x - radius) * (x - radius) + (y - radius) * (y - radius) <= radius * radius + 1e-6

    @Test fun captionBandAndCodeFitInsideCircle() {
        for (text in listOf("example.com", "https://github.com/jpdenzer/omibo-lite", "https://example.com/" + "a".repeat(80))) {
            val qr = okCaption(text)
            val box = requireNotNull(qr.captionBox)
            assertTrue(box.maxTextWidth >= QrCode.CAPTION_MIN_WIDTH)
            val bottom = (box.top + box.height).toDouble()
            val halfW = box.maxTextWidth / 2.0
            assertTrue("band corner outside for $text", insideCircle(radius - halfW, bottom))
            assertTrue(insideCircle(radius + halfW, bottom))
            // No QR module may reach into the band.
            for (y in box.top until size) for (x in 0 until size) {
                assertEquals("module in band at ($x,$y)", QrCode.LIGHT, qr.pixels[y * size + x])
            }
            for (y in 0 until size) for (x in 0 until size) {
                if (qr.pixels[y * size + x] == QrCode.DARK) assertTrue(insideCircle(x + 0.5, y + 0.5))
            }
        }
    }

    @Test fun captionCostsShortLinksLittleSize() {
        val plain = ok("https://github.com/jpdenzer/omibo-lite")
        val captioned = okCaption("https://github.com/jpdenzer/omibo-lite")
        assertTrue("${plain.modulePx} vs ${captioned.modulePx}", captioned.modulePx >= plain.modulePx - 1)
    }

    @Test fun decodesWithWorstCaseBlackBand() {
        val qr = okCaption("https://github.com/jpdenzer/omibo-lite")
        val box = requireNotNull(qr.captionBox)
        val px = qr.pixels.copyOf()
        val x0 = (size - box.maxTextWidth) / 2
        for (y in box.top until box.top + box.height) for (x in x0 until x0 + box.maxTextWidth) px[y * size + x] = QrCode.DARK
        val withBand = QrCode.Result.Ok(px, size, qr.text, qr.modules, qr.modulePx, box)
        assertEquals("https://github.com/jpdenzer/omibo-lite", scanThroughRoundScreen(withBand))
    }

    @Test fun decodesWithTextLikeNoiseInBand() {
        // Stand-in for caption lettering: dense random dark specks across the band,
        // busier than real text and right up against the code's quiet zone.
        val qr = okCaption("https://github.com/jpdenzer/omibo-lite")
        val box = requireNotNull(qr.captionBox)
        val px = qr.pixels.copyOf()
        val rnd = java.util.Random(7)
        val x0 = (size - box.maxTextWidth) / 2
        for (y in box.top until box.top + box.height) for (x in x0 until x0 + box.maxTextWidth) {
            if (rnd.nextInt(100) < 45) px[y * size + x] = QrCode.DARK
        }
        val withText = QrCode.Result.Ok(px, size, qr.text, qr.modules, qr.modulePx, box)
        assertEquals("https://github.com/jpdenzer/omibo-lite", scanThroughRoundScreen(withText))
    }

    @Test fun noCaptionBoxWithoutCaption() {
        assertEquals(null, ok("example.com").captionBox)
    }

    @Test fun normalize() {
        assertEquals("https://example.com", QrCode.normalize("  example.com "))
        assertEquals("https://sub.example.co.uk/a/b?c=d#e", QrCode.normalize("sub.example.co.uk/a/b?c=d#e"))
        assertEquals("https://example.com:8080/x", QrCode.normalize("example.com:8080/x"))
        assertEquals("http://example.com", QrCode.normalize("http://example.com"))
        assertEquals("mailto:a@b.com", QrCode.normalize("mailto:a@b.com"))
        assertEquals("tel:+15551234567", QrCode.normalize("tel:+15551234567"))
        assertEquals("WIFI:T:WPA;S:home;P:pw;;", QrCode.normalize("WIFI:T:WPA;S:home;P:pw;;"))
        assertEquals("hello world", QrCode.normalize("hello world"))
        assertEquals("a@b.com", QrCode.normalize("a@b.com")) // e-mail address, not a domain
        assertEquals("v1.2", QrCode.normalize("v1.2"))     // TLD must be letters
    }
}
