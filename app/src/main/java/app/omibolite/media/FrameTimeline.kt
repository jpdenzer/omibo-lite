package app.omibolite.media

/**
 * Maps variable-length source frames onto a constant-rate output timeline:
 * output frame k (shown at k * frameMs) uses the source frame on screen at that
 * moment. A source frame shorter than one output slot may get zero repeats
 * (dropped), as with FFmpeg's `-r`.
 */
class FrameTimeline(totalMs: Long, private val frameMs: Long = 1000L / PinDisplay.VIDEO_FPS) {

    val outputFrames: Int = ((totalMs + frameMs - 1) / frameMs).toInt().coerceAtLeast(1)

    private var sourceEnd = 0L
    var written = 0
        private set

    val isComplete: Boolean get() = written >= outputFrames

    /** How many output frames the next source frame (lasting [delayMs]) should fill. */
    fun next(delayMs: Int): Int {
        sourceEnd += delayMs
        var n = 0
        while (written + n < outputFrames && (written + n) * frameMs < sourceEnd) n++
        written += n
        return n
    }
}
