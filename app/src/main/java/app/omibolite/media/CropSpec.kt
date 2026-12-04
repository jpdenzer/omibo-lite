package app.omibolite.media

import kotlin.math.roundToInt

/** Pin display: 1.8" round panel driven as a 360x360 square frame. */
object PinDisplay {
    const val SIZE = 360
    const val VIDEO_FPS = 25
    const val VIDEO_BITRATE_BPS = 3_078_000
    const val VIDEO_MAX_MS = 10_000L
    /** The reference app allows longer clips for GIFs than for videos. */
    const val GIF_MAX_MS = 60_000L
}

data class PixelRect(val left: Int, val top: Int, val side: Int)

/**
 * A square crop, independent of the source resolution, so the same spec can
 * be applied to a downscaled preview and to the full-size source.
 *
 * @param centerX crop centre as a fraction of source width (0..1)
 * @param centerY crop centre as a fraction of source height (0..1)
 * @param sideFraction crop side as a fraction of the source's shorter edge (0..1]
 */
data class CropSpec(
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val sideFraction: Float = 1f,
) {
    fun toPixels(width: Int, height: Int): PixelRect {
        val short = minOf(width, height)
        val side = (sideFraction.coerceIn(MIN_SIDE, 1f) * short).roundToInt().coerceIn(1, short)
        val left = (centerX * width - side / 2f).roundToInt().coerceIn(0, width - side)
        val top = (centerY * height - side / 2f).roundToInt().coerceIn(0, height - side)
        return PixelRect(left, top, side)
    }

    /** Returns an equivalent spec whose rectangle lies fully inside the source. */
    fun clamped(width: Int, height: Int): CropSpec {
        val r = toPixels(width, height)
        return CropSpec(
            centerX = (r.left + r.side / 2f) / width,
            centerY = (r.top + r.side / 2f) / height,
            sideFraction = r.side.toFloat() / minOf(width, height),
        )
    }

    companion object {
        const val MIN_SIDE = 0.15f
    }
}
