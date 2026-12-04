package app.omibolite.media

/**
 * The part of a video to send. Keeps the window inside the video, no longer
 * than [maxMs] and no shorter than [minMs]. When one handle is dragged past a
 * limit, the other handle is pushed along rather than blocking the drag.
 */
data class ClipRange(val startMs: Long, val endMs: Long) {
    val lengthMs: Long get() = endMs - startMs

    enum class Handle { Start, End }

    /**
     * Applies a slider change. Returns the new range and which handle moved
     * (null if nothing changed).
     */
    fun adjust(
        newStart: Long,
        newEnd: Long,
        durationMs: Long,
        maxMs: Long = PinDisplay.VIDEO_MAX_MS,
        minMs: Long = MIN_MS,
    ): Pair<ClipRange, Handle?> {
        val min = minOf(minMs, durationMs)
        val max = minOf(maxMs, durationMs)
        val handle = when {
            newStart != startMs -> Handle.Start
            newEnd != endMs -> Handle.End
            else -> return this to null
        }
        var s = newStart.coerceIn(0, durationMs)
        var e = newEnd.coerceIn(0, durationMs)
        if (handle == Handle.Start) {
            s = s.coerceAtMost(durationMs - min)
            if (e - s > max) e = s + max
            if (e - s < min) e = s + min
        } else {
            e = e.coerceAtLeast(min)
            if (e - s > max) s = e - max
            if (e - s < min) s = e - min
        }
        return ClipRange(s, e) to handle
    }

    companion object {
        const val MIN_MS = 500L

        /** Default selection: from the start, as long as allowed. */
        fun initial(durationMs: Long, maxMs: Long = PinDisplay.VIDEO_MAX_MS) =
            ClipRange(0, minOf(durationMs, maxMs).coerceAtLeast(0))
    }
}
