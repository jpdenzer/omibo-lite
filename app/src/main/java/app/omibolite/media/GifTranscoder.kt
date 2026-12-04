package app.omibolite.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Converts an animated GIF to the pin's video format (the reference app does
 * the same with FFmpeg): 360x360 MJPEG AVI at 25 fps, at most [PinDisplay.GIF_MAX_MS].
 * Each GIF frame is cropped and JPEG-encoded once, then repeated on the 25 fps
 * timeline for as long as its delay lasts.
 */
object GifTranscoder {

    private const val MAX_GIF_BYTES = 40 * 1024 * 1024

    data class Probe(val info: GifDecoder.Info, val preview: Bitmap, val bytes: ByteArray)

    fun readBytes(context: Context, uri: Uri): ByteArray {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
                require(buf.size() <= MAX_GIF_BYTES) { "GIF is larger than 40 MB" }
            }
            buf.toByteArray()
        } ?: error("Could not open GIF")
        return bytes
    }

    fun probe(context: Context, uri: Uri): Probe {
        val bytes = readBytes(context, uri)
        val decoder = GifDecoder(bytes)
        val info = decoder.info()
        val first = decoder.frames().firstOrNull() ?: error("GIF has no frames")
        val preview = Bitmap.createBitmap(first.pixels, decoder.width, decoder.height, Bitmap.Config.ARGB_8888)
        return Probe(info, preview, bytes)
    }

    suspend fun transcode(
        context: Context,
        uri: Uri,
        crop: CropSpec,
        outFile: File,
        bytes: ByteArray? = null,
        onProgress: (Float) -> Unit = {},
    ): File {
        val decoder = GifDecoder(bytes ?: readBytes(context, uri))
        val info = decoder.info()
        val timeline = FrameTimeline(info.durationMs.coerceIn(1, PinDisplay.GIF_MAX_MS))

        val src = Bitmap.createBitmap(decoder.width, decoder.height, Bitmap.Config.ARGB_8888)
        var out: Bitmap? = null
        val rate = JpegRateControl()

        AviMjpegWriter(outFile, PinDisplay.SIZE, PinDisplay.SIZE, PinDisplay.VIDEO_FPS).use { avi ->
            for (frame in decoder.frames()) {
                coroutineContext.ensureActive()
                val repeats = timeline.next(frame.delayMs)
                if (repeats == 0) continue // shorter than one 40 ms slot: dropped, as FFmpeg does

                src.setPixels(frame.pixels, 0, decoder.width, 0, 0, decoder.width, decoder.height)
                out = ImageProcessor.render(src, crop, reuse = out)
                val jpeg = ImageProcessor.encodeJpeg(out!!, rate.current)
                rate.update(jpeg.size)
                repeat(repeats) { avi.addFrame(jpeg) }
                onProgress(timeline.written.toFloat() / timeline.outputFrames)
                if (timeline.isComplete) break
            }
            check(avi.frameCount > 0) { "No frames could be decoded" }
        }
        src.recycle()
        out?.recycle()
        return outFile
    }
}
