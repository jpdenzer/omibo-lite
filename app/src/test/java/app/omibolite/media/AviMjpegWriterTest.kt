package app.omibolite.media

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AviMjpegWriterTest {

    private fun ByteBuffer.fourcc(at: Int) = String(ByteArray(4) { get(at + it) }, Charsets.US_ASCII)

    @Test fun writesParsableRiff() {
        val f = File.createTempFile("test", ".avi")
        val frames = listOf(ByteArray(101) { 1 }, ByteArray(200) { 2 }, ByteArray(33) { 3 })
        AviMjpegWriter(f, 360, 360, 25).use { w -> frames.forEach(w::addFrame) }

        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", b.fourcc(0))
        assertEquals(f.length() - 8, b.getInt(4).toLong())
        assertEquals("AVI ", b.fourcc(8))
        assertEquals("LIST", b.fourcc(12))
        assertEquals("hdrl", b.fourcc(20))
        assertEquals("avih", b.fourcc(24))
        assertEquals(40_000, b.getInt(32)) // us per frame
        assertEquals(3, b.getInt(32 + 16)) // total frames
        assertEquals(360, b.getInt(32 + 32))
        assertEquals(360, b.getInt(32 + 36))

        // Walk top-level chunks after hdrl.
        val hdrlEnd = 20 + b.getInt(16)
        assertEquals("LIST", b.fourcc(hdrlEnd))
        assertEquals("movi", b.fourcc(hdrlEnd + 8))
        val moviFourcc = hdrlEnd + 8
        val moviEnd = moviFourcc + b.getInt(hdrlEnd + 4)

        var p = moviFourcc + 4
        val sizes = mutableListOf<Int>()
        while (p < moviEnd) {
            assertEquals("00dc", b.fourcc(p))
            val sz = b.getInt(p + 4)
            sizes += sz
            p += 8 + sz + (sz and 1)
        }
        assertEquals(frames.map { it.size }, sizes)

        assertEquals("idx1", b.fourcc(moviEnd))
        assertEquals(48, b.getInt(moviEnd + 4))
        // First index entry points 4 bytes past the 'movi' fourcc.
        assertEquals(4, b.getInt(moviEnd + 8 + 8))
        assertEquals(101, b.getInt(moviEnd + 8 + 12))
        assertEquals(f.length(), (moviEnd + 8 + 48).toLong())
        f.delete()
    }
}
