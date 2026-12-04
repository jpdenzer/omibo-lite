package app.omibolite.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTimelineTest {

    @Test fun mapsDelaysTo25fps() {
        // 100 ms + 250 ms + 40 ms = 390 ms → 10 output frames at 40 ms.
        val t = FrameTimeline(390)
        assertEquals(10, t.outputFrames)
        // Slots at 0,40,80 | 120..320 | 360
        assertEquals(listOf(3, 6, 1), listOf(t.next(100), t.next(250), t.next(40)))
        assertTrue(t.isComplete)
    }

    @Test fun shortFramesAreDroppedButTimeIsKept() {
        val t = FrameTimeline(200)
        assertEquals(5, t.outputFrames)
        assertEquals(1, t.next(10))  // slot 0
        assertEquals(0, t.next(10))  // ends at 20 ms, no new slot starts
        assertEquals(1, t.next(30))  // ends at 50 ms: slot 1 (40 ms)
        assertEquals(3, t.next(150)) // slots 2..4
        assertTrue(t.isComplete)
    }

    @Test fun capsAtTotal() {
        val t = FrameTimeline(PinDisplay.GIF_MAX_MS)
        assertEquals(1500, t.outputFrames)
        var sum = 0
        repeat(1000) { sum += t.next(100) } // 100 s of source
        assertEquals(1500, sum)
    }

    @Test fun alwaysAtLeastOneFrame() {
        assertEquals(1, FrameTimeline(1).outputFrames)
    }
}
