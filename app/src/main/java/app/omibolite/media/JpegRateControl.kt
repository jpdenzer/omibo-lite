package app.omibolite.media

/**
 * Nudges JPEG quality towards the pin's target of about 3078 kbit/s at 25 fps
 * (≈15 KB per frame), as the reference app's FFmpeg `-b:v 3078k` does.
 */
class JpegRateControl(private var quality: Int = 85) {
    val current: Int get() = quality

    fun update(frameBytes: Int) {
        quality = when {
            frameBytes > TARGET_FRAME_BYTES * 1.2 -> (quality - 5).coerceAtLeast(40)
            frameBytes < TARGET_FRAME_BYTES * 0.8 -> (quality + 3).coerceAtMost(95)
            else -> quality
        }
    }

    companion object {
        const val TARGET_FRAME_BYTES = PinDisplay.VIDEO_BITRATE_BPS / 8 / PinDisplay.VIDEO_FPS
    }
}
