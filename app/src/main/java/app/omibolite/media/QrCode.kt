package app.omibolite.media

import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Renders a QR code for the pin's round 360x360 display.
 *
 * The round screen hides the corners of the square frame, so the code,
 * including a quiet-zone margin, is laid out inside the largest square that
 * fits in the circle (about 254 px). Each module is a whole number of pixels so
 * edges stay crisp through JPEG compression. The rest of the frame is white,
 * which gives the code a much wider quiet zone in practice. Pure Kotlin + ZXing,
 * so it is unit-testable on the JVM.
 */
object QrCode {

    const val MAX_CHARS = 600

    /** Margin, in modules, kept inside the inscribed square. */
    const val QUIET_MODULES = 2

    /** Smaller modules can't be scanned reliably from a 1.8" screen. */
    const val MIN_MODULE_PX = 3

    /** Above this (QR version 6), scanning gets fussy at arm's length. */
    const val HARD_TO_SCAN_MODULES = 41

    const val DARK = 0xFF000000.toInt()
    const val LIGHT = 0xFFFFFFFF.toInt()

    /** Caption band under the code: height in px, and narrowest usable width. */
    const val CAPTION_HEIGHT = 34
    const val CAPTION_MIN_WIDTH = 150
    const val MAX_CAPTION_CHARS = 30

    /**
     * Where a caption may be drawn: a band [top, top+height) centred horizontally.
     * [maxTextWidth] is the chord width of the circle at the band's bottom edge,
     * its narrowest point, so centred text up to that width stays fully visible.
     */
    data class CaptionBox(val top: Int, val height: Int, val maxTextWidth: Int)

    sealed interface Result {
        data object Empty : Result
        data object TooLong : Result
        class Ok(
            /** ARGB pixels, size x size. */
            val pixels: IntArray,
            val size: Int,
            /** The exact text encoded (after [normalize]). */
            val text: String,
            val modules: Int,
            val modulePx: Int,
            /** Reserved caption band, or null when rendered without a caption. */
            val captionBox: CaptionBox? = null,
        ) : Result {
            val hardToScan: Boolean get() = modules > HARD_TO_SCAN_MODULES
        }
    }

    // A scheme is never followed by a port number, so `example.com:8080` isn't one.
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:(?!\\d)")
    private val bareDomainRegex = Regex("^[^\\s/:@]+\\.[a-zA-Z]{2,}(:\\d+)?([/?#].*)?$")

    /**
     * Trims the input and turns a bare domain such as `example.com/path` into
     * `https://example.com/path`. Text with a scheme (`http:`, `mailto:`, `tel:`,
     * `WIFI:`…) and free text are left as typed.
     */
    fun normalize(input: String): String {
        val t = input.trim()
        if (t.isEmpty() || schemeRegex.containsMatchIn(t)) return t
        return if (bareDomainRegex.matches(t)) "https://$t" else t
    }

    /** Square (code plus quiet zone) placed at [top], [left], with optional caption band. */
    private class Layout(val left: Int, val top: Int, val modulePx: Int, val caption: CaptionBox?)

    /**
     * Largest module size whose code (with quiet zone), and the caption band
     * below it if asked for, fits inside the round display. Returns null if
     * modules would be smaller than [MIN_MODULE_PX].
     */
    private fun layout(modules: Int, size: Int, withCaption: Boolean): Layout? {
        val c = size / 2.0
        val r = size / 2.0
        val span = modules + 2 * QUIET_MODULES
        for (modulePx in (size / span) downTo MIN_MODULE_PX) {
            val s = span * modulePx
            val half = s / 2.0
            if (half * half * 2 <= r * r && !withCaption) {
                // Centred: all four corners on or inside the circle.
                val o = (size - s) / 2
                return Layout(o, o, modulePx, null)
            }
            if (!withCaption || half >= r) continue
            // Push the code as high as its top corners allow, then fit the band below.
            val top = ceil(c - sqrt(r * r - half * half)).toInt()
            val bottom = top + s
            val dyBottom = bottom - c
            if (half * half + dyBottom * dyBottom > r * r) continue
            val bandBottom = bottom + CAPTION_HEIGHT
            val dyBand = bandBottom - c
            if (dyBand >= r) continue
            val chord = (2 * sqrt(r * r - dyBand * dyBand)).toInt()
            if (chord < CAPTION_MIN_WIDTH) continue
            return Layout((size - s) / 2, top, modulePx, CaptionBox(bottom, CAPTION_HEIGHT, chord))
        }
        return null
    }

    /**
     * @param withCaption reserve a band under the code for a caption, which the
     * caller draws (see QrImage). The code moves up and shrinks only as needed.
     */
    fun render(input: String, size: Int = PinDisplay.SIZE, withCaption: Boolean = false): Result {
        val text = normalize(input)
        if (text.isEmpty()) return Result.Empty
        if (text.length > MAX_CHARS) return Result.TooLong

        // Only ask for UTF-8 (which adds an ECI header) when the text needs it;
        // plain ISO-8859-1 is the most widely supported by scanners.
        val needsUtf8 = text.any { it.code > 0xFF }
        val hints = if (needsUtf8) mapOf(EncodeHintType.CHARACTER_SET to "UTF-8") else emptyMap()
        val qr = try {
            Encoder.encode(text, ErrorCorrectionLevel.M, hints)
        } catch (e: WriterException) {
            return Result.TooLong
        }
        val matrix = qr.matrix
        val modules = matrix.width

        val lay = layout(modules, size, withCaption) ?: return Result.TooLong
        val modulePx = lay.modulePx
        val originX = lay.left + QUIET_MODULES * modulePx
        val originY = lay.top + QUIET_MODULES * modulePx
        val pixels = IntArray(size * size) { LIGHT }
        for (my in 0 until modules) {
            for (mx in 0 until modules) {
                if (matrix.get(mx, my).toInt() != 1) continue
                val x0 = originX + mx * modulePx
                val y0 = originY + my * modulePx
                for (y in y0 until y0 + modulePx) {
                    val row = y * size
                    for (x in x0 until x0 + modulePx) pixels[row + x] = DARK
                }
            }
        }
        return Result.Ok(pixels, size, text, modules, modulePx, lay.caption)
    }
}
