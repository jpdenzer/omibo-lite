package app.omibolite.media

import app.omibolite.media.ClipRange.Handle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipRangeTest {
    private val dur = 30_000L

    @Test fun initialIsFirstTenSecondsOrWholeClip() {
        assertEquals(ClipRange(0, 10_000), ClipRange.initial(30_000))
        assertEquals(ClipRange(0, 4_200), ClipRange.initial(4_200))
    }

    @Test fun movingEndShortensClip() {
        val (r, h) = ClipRange(0, 10_000).adjust(0, 6_000, dur)
        assertEquals(ClipRange(0, 6_000), r)
        assertEquals(Handle.End, h)
    }

    @Test fun startPushesEndToKeepTenSecondMax() {
        val (r, h) = ClipRange(0, 10_000).adjust(5_000, 10_000, dur)
        assertEquals(ClipRange(5_000, 10_000), r) // still within 10 s: end stays
        assertEquals(Handle.Start, h)
        val (r2, _) = ClipRange(5_000, 10_000).adjust(5_000, 20_000, dur)
        assertEquals(ClipRange(10_000, 20_000), r2) // end dragged out: start follows
    }

    @Test fun keepsMinimumLength() {
        val (r, _) = ClipRange(2_000, 6_000).adjust(5_900, 6_000, dur)
        assertEquals(ClipRange(5_900, 6_400), r) // start pushes end out to 0.5 s
        val (r2, _) = ClipRange(2_000, 6_000).adjust(2_000, 2_100, dur)
        assertEquals(ClipRange(1_600, 2_100), r2) // end pushes start back
    }

    @Test fun staysInsideVideo() {
        val (r, _) = ClipRange(0, 10_000).adjust(29_900, 10_000, dur)
        assertEquals(ClipRange(29_500, 30_000), r)
        val (r2, _) = ClipRange(20_000, 30_000).adjust(20_000, 200, dur)
        assertEquals(ClipRange(0, 500), r2)
    }

    @Test fun shortVideoAllowsWholeLength() {
        val (r, _) = ClipRange(0, 300).adjust(0, 200, 300)
        assertEquals(ClipRange(0, 300), r) // min length shrinks to the video length
    }

    @Test fun noChangeReportsNoHandle() {
        assertNull(ClipRange(0, 1_000).adjust(0, 1_000, dur).second)
    }
}
