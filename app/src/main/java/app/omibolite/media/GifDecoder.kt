package app.omibolite.media

/**
 * Small, dependency-free GIF87a/89a decoder producing fully composited ARGB
 * frames. It handles global and local colour tables, transparency, interlacing
 * and the frame disposal methods (none, keep, restore to background, restore
 * to previous). Pure Kotlin, so it is unit-testable on the JVM.
 */
class GifDecoder(private val data: ByteArray) {

    data class Info(val width: Int, val height: Int, val frameCount: Int, val durationMs: Long)

    /**
     * One composited frame. [pixels] is a shared ARGB buffer (width*height) that is
     * overwritten by the next frame: copy it if you need to keep it.
     */
    class Frame(val index: Int, val pixels: IntArray, val delayMs: Int)

    val width: Int
    val height: Int
    private val globalTable: IntArray?
    private val firstBlock: Int

    init {
        require(data.size >= 13) { "Not a GIF (too short)" }
        val sig = String(data, 0, 6, Charsets.US_ASCII)
        require(sig == "GIF87a" || sig == "GIF89a") { "Not a GIF" }
        width = u16(6)
        height = u16(8)
        require(width > 0 && height > 0) { "Invalid GIF dimensions" }
        val packed = u8(10)
        var p = 13
        globalTable = if (packed and 0x80 != 0) {
            val n = 2 shl (packed and 7)
            readTable(p, n).also { p += 3 * n }
        } else {
            null
        }
        firstBlock = p
    }

    /** Walks the file without LZW-decoding pixels: cheap frame count and duration. */
    fun info(): Info {
        var count = 0
        var total = 0L
        scan { delay ->
            count++
            total += delay
        }
        return Info(width, height, count, total)
    }

    /** Lazily decoded frames. Iterating twice decodes twice. */
    fun frames(): Sequence<Frame> = Sequence { FrameIterator() }

    /** Iterates frames lazily, keeping only one composited canvas in memory. */
    private inner class FrameIterator : Iterator<Frame> {
        private val canvas = IntArray(width * height)
        private var previous: IntArray? = null
        private var pos = firstBlock
        private var index = 0
        private var pending: Frame? = null
        private var pendingDispose: (() -> Unit)? = null
        private var done = false

        // Graphic Control Extension state, applying to the next image only.
        private var gceDelay = DEFAULT_DELAY_MS
        private var gceDisposal = 0
        private var gceTransparent = -1

        override fun hasNext(): Boolean {
            if (pending == null && !done) advance()
            return pending != null
        }

        override fun next(): Frame {
            if (!hasNext()) throw NoSuchElementException()
            return pending!!.also { pending = null }
        }

        private fun advance() {
            pendingDispose?.invoke()
            pendingDispose = null
            while (pos < data.size) {
                when (u8(pos++)) {
                    0x21 -> pos = readExtension(pos)
                    0x2C -> {
                        decodeImage()
                        return
                    }
                    0x3B -> break
                    else -> break // Unknown block: treat as end of stream.
                }
            }
            done = true
        }

        private fun readExtension(start: Int): Int {
            var p = start
            val label = u8(p++)
            if (label == 0xF9 && p + 5 < data.size) {
                val packed = u8(p + 1)
                gceDisposal = (packed shr 2) and 7
                gceDelay = normaliseDelay(u16(p + 2))
                gceTransparent = if (packed and 1 != 0) u8(p + 4) else -1
            }
            return skipSubBlocks(p)
        }

        private fun decodeImage() {
            val ix = u16(pos)
            val iy = u16(pos + 2)
            val iw = u16(pos + 4)
            val ih = u16(pos + 6)
            val packed = u8(pos + 8)
            pos += 9
            val table = if (packed and 0x80 != 0) {
                val n = 2 shl (packed and 7)
                readTable(pos, n).also { pos += 3 * n }
            } else {
                globalTable ?: IntArray(256) { 0xFF000000.toInt() }
            }
            val interlaced = packed and 0x40 != 0
            val minCodeSize = u8(pos++)
            val (lzwData, next) = collectSubBlocks(pos)
            pos = next
            val indices = lzwDecode(lzwData, minCodeSize, iw * ih)

            val disposal = gceDisposal
            val transparent = gceTransparent
            if (disposal == 3) previous = canvas.copyOf()

            for (row in 0 until ih) {
                val y = iy + (if (interlaced) interlacedRow(row, ih) else row)
                if (y !in 0 until height) continue
                val src = row * iw
                val dst = y * width
                for (col in 0 until iw) {
                    val x = ix + col
                    if (x !in 0 until width) continue
                    val idx = indices[src + col].toInt() and 0xFF
                    if (idx == transparent) continue
                    canvas[dst + x] = if (idx < table.size) table[idx] else 0xFF000000.toInt()
                }
            }

            pending = Frame(index++, canvas, gceDelay)
            pendingDispose = when (disposal) {
                2 -> { -> clearRect(ix, iy, iw, ih) }
                3 -> { -> previous?.copyInto(canvas) }
                else -> null
            }
            gceDelay = DEFAULT_DELAY_MS
            gceDisposal = 0
            gceTransparent = -1
        }

        private fun clearRect(x0: Int, y0: Int, w: Int, h: Int) {
            for (y in maxOf(0, y0) until minOf(height, y0 + h)) {
                val row = y * width
                for (x in maxOf(0, x0) until minOf(width, x0 + w)) canvas[row + x] = 0
            }
        }
    }

    /** Header-only walk used by [info]: reports each image's delay without decoding it. */
    private inline fun scan(onFrame: (delayMs: Int) -> Unit) {
        var p = firstBlock
        var delay = DEFAULT_DELAY_MS
        while (p < data.size) {
            when (u8(p++)) {
                0x21 -> {
                    val label = u8(p++)
                    if (label == 0xF9 && p + 5 < data.size) delay = normaliseDelay(u16(p + 2))
                    p = skipSubBlocks(p)
                }
                0x2C -> {
                    val packed = u8(p + 8)
                    p += 9
                    if (packed and 0x80 != 0) p += 3 * (2 shl (packed and 7))
                    p += 1 // LZW min code size
                    p = skipSubBlocks(p)
                    onFrame(delay)
                    delay = DEFAULT_DELAY_MS
                }
                else -> return
            }
        }
    }

    private fun u8(p: Int): Int = if (p < data.size) data[p].toInt() and 0xFF else 0
    private fun u16(p: Int): Int = u8(p) or (u8(p + 1) shl 8)

    private fun readTable(p: Int, n: Int): IntArray = IntArray(n) { i ->
        val o = p + 3 * i
        (0xFF shl 24) or (u8(o) shl 16) or (u8(o + 1) shl 8) or u8(o + 2)
    }

    private fun skipSubBlocks(start: Int): Int {
        var p = start
        while (p < data.size) {
            val len = u8(p++)
            if (len == 0) break
            p += len
        }
        return p
    }

    private fun collectSubBlocks(start: Int): Pair<ByteArray, Int> {
        var p = start
        var total = 0
        while (p < data.size) {
            val len = u8(p++)
            if (len == 0) break
            total += len
            p += len
        }
        val out = ByteArray(total)
        var o = 0
        p = start
        while (p < data.size) {
            val len = u8(p++)
            if (len == 0) break
            val n = minOf(len, data.size - p)
            System.arraycopy(data, p, out, o, n)
            o += n
            p += len
        }
        return out to p
    }

    companion object {
        /** Browsers treat delays of 0–10 ms as 100 ms; so do we. */
        const val DEFAULT_DELAY_MS = 100

        fun normaliseDelay(centiseconds: Int): Int =
            if (centiseconds <= 1) DEFAULT_DELAY_MS else centiseconds * 10

        /** Maps the n-th stored row of an interlaced image to its display row. */
        fun interlacedRow(n: Int, h: Int): Int {
            val pass1 = (h + 7) / 8
            val pass2 = (h + 3) / 8
            val pass3 = (h + 1) / 4
            return when {
                n < pass1 -> n * 8
                n < pass1 + pass2 -> (n - pass1) * 8 + 4
                n < pass1 + pass2 + pass3 -> (n - pass1 - pass2) * 4 + 2
                else -> (n - pass1 - pass2 - pass3) * 2 + 1
            }
        }

        /** GIF variable-length LZW decoder. Missing data leaves the remaining pixels at 0. */
        fun lzwDecode(input: ByteArray, minCodeSize: Int, pixelCount: Int): ByteArray {
            val out = ByteArray(pixelCount)
            if (minCodeSize !in 1..11) return out
            val clear = 1 shl minCodeSize
            val eoi = clear + 1
            val prefix = IntArray(4096)
            val suffix = ByteArray(4096)
            val stack = ByteArray(4097)
            for (i in 0 until clear) suffix[i] = i.toByte()

            var codeSize = minCodeSize + 1
            var codeMask = (1 shl codeSize) - 1
            var available = clear + 2
            var oldCode = -1
            var first = 0
            var datum = 0
            var bits = 0
            var inPos = 0
            var outPos = 0

            while (outPos < pixelCount) {
                while (bits < codeSize) {
                    if (inPos >= input.size) return out
                    datum = datum or ((input[inPos++].toInt() and 0xFF) shl bits)
                    bits += 8
                }
                val code = datum and codeMask
                datum = datum ushr codeSize
                bits -= codeSize

                if (code == clear) {
                    codeSize = minCodeSize + 1
                    codeMask = (1 shl codeSize) - 1
                    available = clear + 2
                    oldCode = -1
                    continue
                }
                if (code == eoi) break
                if (oldCode == -1) {
                    if (code >= clear) return out // corrupt stream
                    out[outPos++] = suffix[code]
                    oldCode = code
                    first = code
                    continue
                }
                if (code > available) return out // corrupt stream

                var sp = 0
                var c = code
                if (c == available) {
                    stack[sp++] = first.toByte()
                    c = oldCode
                }
                while (c >= clear) {
                    stack[sp++] = suffix[c]
                    c = prefix[c]
                }
                first = suffix[c].toInt() and 0xFF
                stack[sp++] = first.toByte()

                if (available < 4096) {
                    prefix[available] = oldCode
                    suffix[available] = first.toByte()
                    available++
                    if (available and codeMask == 0 && available < 4096) {
                        codeSize++
                        codeMask = (1 shl codeSize) - 1
                    }
                }
                oldCode = code
                while (sp > 0 && outPos < pixelCount) out[outPos++] = stack[--sp]
            }
            return out
        }
    }
}
