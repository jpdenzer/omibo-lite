package app.omibolite.media

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal AVI 1.0 (RIFF) writer for a single Motion-JPEG video stream.
 *
 * Layout:
 * ```
 * RIFF 'AVI '
 *   LIST 'hdrl'
 *     avih
 *     LIST 'strl'
 *       strh (vids/MJPG)
 *       strf (BITMAPINFOHEADER, MJPG)
 *   LIST 'movi'
 *     00dc <jpeg> ...
 *   idx1
 * ```
 * Every frame is a keyframe. The header is rewritten with final counts in [close].
 * Pure java.io, so it is unit-testable on the JVM.
 */
class AviMjpegWriter(
    file: File,
    private val width: Int,
    private val height: Int,
    private val fps: Int,
) : Closeable {

    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val frameOffsets = ArrayList<Int>()
    private val frameSizes = ArrayList<Int>()
    private var maxFrame = 0
    private var closed = false

    val frameCount: Int get() = frameSizes.size

    init {
        raf.write(header(totalFrames = 0, moviSize = 4, riffSize = 0))
    }

    fun addFrame(jpeg: ByteArray) {
        check(!closed) { "writer closed" }
        // Offsets in idx1 are relative to the 'movi' fourcc.
        val offset = (raf.filePointer - MOVI_FOURCC_POS).toInt()
        raf.write(fourcc("00dc"))
        raf.write(le32(jpeg.size))
        raf.write(jpeg)
        if (jpeg.size % 2 == 1) raf.write(0)
        frameOffsets += offset
        frameSizes += jpeg.size
        maxFrame = maxOf(maxFrame, jpeg.size)
    }

    override fun close() {
        if (closed) return
        closed = true
        val moviEnd = raf.filePointer
        val moviSize = (moviEnd - MOVI_FOURCC_POS).toInt()

        val idx = ByteBuffer.allocate(8 + 16 * frameCount).order(ByteOrder.LITTLE_ENDIAN)
        idx.put(fourcc("idx1")).putInt(16 * frameCount)
        for (i in 0 until frameCount) {
            idx.put(fourcc("00dc")).putInt(AVIIF_KEYFRAME).putInt(frameOffsets[i]).putInt(frameSizes[i])
        }
        raf.write(idx.array())

        val riffSize = (raf.filePointer - 8).toInt()
        raf.seek(0)
        raf.write(header(frameCount, moviSize, riffSize))
        raf.close()
    }

    private fun header(totalFrames: Int, moviSize: Int, riffSize: Int): ByteArray {
        val b = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        val usPerFrame = 1_000_000 / fps
        val suggested = (maxFrame + 8).coerceAtLeast(0)

        b.put(fourcc("RIFF")).putInt(riffSize).put(fourcc("AVI "))
        b.put(fourcc("LIST")).putInt(HDRL_SIZE).put(fourcc("hdrl"))

        // MainAVIHeader
        b.put(fourcc("avih")).putInt(56)
        b.putInt(usPerFrame)
        b.putInt(suggested * fps) // dwMaxBytesPerSec
        b.putInt(0) // dwPaddingGranularity
        b.putInt(AVIF_HASINDEX)
        b.putInt(totalFrames)
        b.putInt(0) // dwInitialFrames
        b.putInt(1) // dwStreams
        b.putInt(suggested)
        b.putInt(width).putInt(height)
        repeat(4) { b.putInt(0) }

        b.put(fourcc("LIST")).putInt(STRL_SIZE).put(fourcc("strl"))

        // AVIStreamHeader
        b.put(fourcc("strh")).putInt(56)
        b.put(fourcc("vids")).put(fourcc("MJPG"))
        b.putInt(0) // dwFlags
        b.putShort(0).putShort(0) // wPriority, wLanguage
        b.putInt(0) // dwInitialFrames
        b.putInt(1).putInt(fps) // dwScale, dwRate
        b.putInt(0) // dwStart
        b.putInt(totalFrames) // dwLength
        b.putInt(suggested)
        b.putInt(-1) // dwQuality
        b.putInt(0) // dwSampleSize
        b.putShort(0).putShort(0).putShort(width.toShort()).putShort(height.toShort())

        // BITMAPINFOHEADER
        b.put(fourcc("strf")).putInt(40)
        b.putInt(40).putInt(width).putInt(height)
        b.putShort(1).putShort(24)
        b.put(fourcc("MJPG"))
        b.putInt(width * height * 3)
        repeat(4) { b.putInt(0) }

        b.put(fourcc("LIST")).putInt(moviSize).put(fourcc("movi"))
        check(b.position() == HEADER_SIZE)
        return b.array()
    }

    companion object {
        private const val AVIF_HASINDEX = 0x10
        private const val AVIIF_KEYFRAME = 0x10
        private const val STRL_SIZE = 4 + (8 + 56) + (8 + 40)
        private const val HDRL_SIZE = 4 + (8 + 56) + (8 + STRL_SIZE)
        /** RIFF(12) + LIST hdrl(8 + HDRL_SIZE) + LIST movi header(12). */
        const val HEADER_SIZE = 12 + 8 + HDRL_SIZE + 12
        private const val MOVI_FOURCC_POS = HEADER_SIZE - 4L

        fun fourcc(s: String): ByteArray = s.toByteArray(Charsets.US_ASCII).also { require(it.size == 4) }
        private fun le32(v: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    }
}
