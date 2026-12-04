package app.omibolite.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class GifDecoderTest {

    private fun resource(name: String): ByteArray =
        requireNotNull(javaClass.classLoader!!.getResourceAsStream("gif/$name")) { name }.use { it.readBytes() }

    /** Pillow's RGBA bytes → ARGB ints (transparent pixels compare as 0). */
    private fun expectedArgb(rgba: ByteArray): IntArray = IntArray(rgba.size / 4) { i ->
        val r = rgba[4 * i].toInt() and 0xFF
        val g = rgba[4 * i + 1].toInt() and 0xFF
        val b = rgba[4 * i + 2].toInt() and 0xFF
        val a = rgba[4 * i + 3].toInt() and 0xFF
        if (a == 0) 0 else (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    @Test fun decodesNoiseLikePillow() {
        // 256-colour random noise forces LZW code sizes up to 12 bits and table resets.
        val d = GifDecoder(resource("noise.gif"))
        assertEquals(64, d.width)
        assertEquals(48, d.height)
        val frames = d.frames().map { it.pixels.copyOf() }.toList()
        assertEquals(1, frames.size)
        assertArrayEquals(expectedArgb(resource("noise.rgba")), frames[0])
    }

    @Test fun decodesInterlacedLikePillow() {
        val d = GifDecoder(resource("interlaced.gif"))
        val frame = d.frames().first().pixels
        assertArrayEquals(expectedArgb(resource("interlaced.rgba")), frame)
    }

    @Test fun readsDelaysFromPillowAnimation() {
        val d = GifDecoder(resource("anim.gif"))
        val info = d.info()
        assertEquals(3, info.frameCount)
        assertEquals(390, info.durationMs)
        val frames = d.frames().map { it.delayMs to it.pixels[0] }.toList()
        assertEquals(listOf(100, 250, 40), frames.map { it.first })
        assertEquals(
            listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt()),
            frames.map { it.second },
        )
    }

    @Test fun compositesOptimisedAnimationLikePillow() {
        // Pillow-optimised GIF: frame 1 is full size, later frames are small patches.
        val d = GifDecoder(resource("moving.gif"))
        val expected = expectedArgb(resource("moving.rgba"))
        val n = d.width * d.height
        val frames = d.frames().map { it.pixels.copyOf() }.toList()
        assertEquals(12, frames.size)
        frames.forEachIndexed { i, f ->
            assertArrayEquals("frame $i", expected.copyOfRange(i * n, (i + 1) * n), f)
        }
        assertEquals(1060, d.info().durationMs)
    }

    @Test fun interlaceRowOrder() {
        // Standard 4-pass order for an 8-row image.
        assertEquals(listOf(0, 4, 2, 6, 1, 3, 5, 7), (0 until 8).map { GifDecoder.interlacedRow(it, 8) })
        // Every display row appears exactly once, for awkward heights too.
        for (h in 1..29) {
            assertEquals((0 until h).toList(), (0 until h).map { GifDecoder.interlacedRow(it, h) }.sorted())
        }
    }

    // ---- Hand-built GIF: disposal, transparency, offsets, delays ---------------

    private val black = 0xFF000000.toInt()
    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test fun compositingAndDisposal() {
        val gif = TinyGif(4, 4, listOf(black, red, green, blue, white))
            // F1: full red, keep.
            .frame(0, 0, 4, 4, IntArray(16) { 1 }, delayCs = 10, disposal = 1)
            // F2: 2x2 green at (1,1); its top-left pixel is transparent. Then restore to background.
            .frame(1, 1, 2, 2, intArrayOf(3, 2, 2, 2), delayCs = 20, disposal = 2, transparent = 3)
            // F3: blue at (0,0), restore to previous afterwards; delay 0 → 100 ms default.
            .frame(0, 0, 1, 1, intArrayOf(3), delayCs = 0, disposal = 3)
            // F4: white at (3,3) with no graphic control extension at all.
            .frame(3, 3, 1, 1, intArrayOf(4), gce = false)
            .bytes()

        val d = GifDecoder(gif)
        val info = d.info()
        assertEquals(4, info.frameCount)
        assertEquals(500, info.durationMs)

        val frames = d.frames().map { it.delayMs to it.pixels.copyOf() }.toList()
        assertEquals(listOf(100, 200, 100, 100), frames.map { it.first })

        fun grid(vararg rows: String) = rows.joinToString("").map {
            when (it) {
                'R' -> red; 'G' -> green; 'B' -> blue; 'W' -> white; '.' -> 0; else -> error(it)
            }
        }.toIntArray()

        assertArrayEquals(grid("RRRR", "RRRR", "RRRR", "RRRR"), frames[0].second)
        assertArrayEquals(grid("RRRR", "RRGR", "RGGR", "RRRR"), frames[1].second)
        // F2's rectangle was cleared to transparent; F3 draws blue at (0,0).
        assertArrayEquals(grid("BRRR", "R..R", "R..R", "RRRR"), frames[2].second)
        // F3 restored to the canvas as it was before F3; F4 adds white.
        assertArrayEquals(grid("RRRR", "R..R", "R..R", "RRRW"), frames[3].second)
    }

    @Test fun truncatedFileDoesNotCrash() {
        val full = resource("noise.gif")
        val cut = full.copyOf(full.size / 2)
        val frames = GifDecoder(cut).frames().toList()
        assertTrue(frames.size <= 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonGif() {
        GifDecoder("PNG not a gif at all".toByteArray())
    }

    /** Minimal GIF89a writer using "uncompressed" LZW (literal codes + periodic clears). */
    private class TinyGif(val w: Int, val h: Int, palette: List<Int>) {
        private val out = ByteArrayOutputStream()

        init {
            out.write("GIF89a".toByteArray())
            le16(w); le16(h)
            out.write(0x80 or 7) // global table, 256 entries
            out.write(0); out.write(0)
            for (i in 0 until 256) {
                val c = palette.getOrElse(i) { black() }
                out.write((c shr 16) and 0xFF); out.write((c shr 8) and 0xFF); out.write(c and 0xFF)
            }
        }

        private fun black() = 0xFF000000.toInt()
        private fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }

        fun frame(
            x: Int, y: Int, fw: Int, fh: Int, indices: IntArray,
            delayCs: Int = 10, disposal: Int = 0, transparent: Int = -1, gce: Boolean = true,
        ): TinyGif {
            if (gce) {
                out.write(0x21); out.write(0xF9); out.write(4)
                out.write((disposal shl 2) or (if (transparent >= 0) 1 else 0))
                le16(delayCs)
                out.write(if (transparent >= 0) transparent else 0)
                out.write(0)
            }
            out.write(0x2C); le16(x); le16(y); le16(fw); le16(fh); out.write(0)
            out.write(8) // LZW minimum code size
            val codes = ArrayList<Int>()
            indices.forEachIndexed { i, v ->
                if (i % 200 == 0) codes += 256 // clear keeps the code size at 9 bits
                codes += v
            }
            codes += 257 // end of information
            val packed = ByteArrayOutputStream()
            var acc = 0; var bits = 0
            for (c in codes) {
                acc = acc or (c shl bits); bits += 9
                while (bits >= 8) { packed.write(acc and 0xFF); acc = acc ushr 8; bits -= 8 }
            }
            if (bits > 0) packed.write(acc and 0xFF)
            val data = packed.toByteArray()
            var p = 0
            while (p < data.size) {
                val n = minOf(255, data.size - p)
                out.write(n); out.write(data, p, n); p += n
            }
            out.write(0)
            return this
        }

        fun bytes(): ByteArray = out.toByteArray() + byteArrayOf(0x3B)
    }
}
