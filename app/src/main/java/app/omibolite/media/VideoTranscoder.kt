package app.omibolite.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.roundToInt

data class VideoInfo(val durationMs: Long, val preview: Bitmap)

/**
 * Transcodes a clip to the pin's format: 360x360 Motion-JPEG in AVI, 25 fps,
 * no audio, about 3078 kbit/s, at most 10 s. Uses only platform APIs (no
 * FFmpeg): frames come from [MediaMetadataRetriever], are cropped and scaled,
 * then JPEG-encoded with a small rate controller aimed at the target bitrate.
 */
object VideoTranscoder {

    private const val TARGET_FRAME_BYTES = PinDisplay.VIDEO_BITRATE_BPS / 8 / PinDisplay.VIDEO_FPS

    fun probe(context: Context, uri: Uri, atMs: Long = 0): VideoInfo {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val frame = mmr.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: error("Could not decode a video frame")
            return VideoInfo(duration, downscale(frame, 1280))
        } finally {
            mmr.release()
        }
    }

    suspend fun transcode(
        context: Context,
        uri: Uri,
        crop: CropSpec,
        startMs: Long,
        outFile: File,
        onProgress: (Float) -> Unit = {},
    ): File {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val clipMs = (duration - startMs).coerceIn(0, PinDisplay.VIDEO_MAX_MS)
            require(clipMs > 0) { "Selected start is past the end of the video" }
            val frames = ceil(clipMs * PinDisplay.VIDEO_FPS / 1000.0).toInt().coerceAtLeast(1)
            val frameUs = 1_000_000L / PinDisplay.VIDEO_FPS

            val (srcW, srcH) = displaySize(mmr)
            // Decode just large enough that the crop square still has >= 360 px.
            val sidePx = crop.toPixels(srcW, srcH).side
            val decodeScale = (PinDisplay.SIZE.toFloat() / sidePx).coerceAtMost(1f)
            val decW = (srcW * decodeScale).roundToInt().coerceAtLeast(1)
            val decH = (srcH * decodeScale).roundToInt().coerceAtLeast(1)

            var quality = 85
            var reuse: Bitmap? = null
            AviMjpegWriter(outFile, PinDisplay.SIZE, PinDisplay.SIZE, PinDisplay.VIDEO_FPS).use { avi ->
                for (i in 0 until frames) {
                    coroutineContext.ensureActive()
                    val t = startMs * 1000 + i * frameUs
                    val frame = grab(mmr, t, decW, decH) ?: continue
                    val out = ImageProcessor.render(frame, crop, reuse = reuse)
                    if (frame !== out) frame.recycle()
                    reuse = out
                    val jpeg = ImageProcessor.encodeJpeg(out, quality)
                    avi.addFrame(jpeg)
                    quality = when {
                        jpeg.size > TARGET_FRAME_BYTES * 1.2 -> (quality - 5).coerceAtLeast(40)
                        jpeg.size < TARGET_FRAME_BYTES * 0.8 -> (quality + 3).coerceAtMost(95)
                        else -> quality
                    }
                    onProgress((i + 1).toFloat() / frames)
                }
                check(avi.frameCount > 0) { "No frames could be decoded" }
            }
            reuse?.recycle()
            return outFile
        } finally {
            mmr.release()
        }
    }

    private fun grab(mmr: MediaMetadataRetriever, timeUs: Long, w: Int, h: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            mmr.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
        } else {
            mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
        }

    /** Frame size as returned by the retriever, which applies the rotation metadata. */
    private fun displaySize(mmr: MediaMetadataRetriever): Pair<Int, Int> {
        val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        require(w > 0 && h > 0) { "Unknown video dimensions" }
        return if (rot == 90 || rot == 270) h to w else w to h
    }

    private fun downscale(b: Bitmap, maxSide: Int): Bitmap {
        val s = maxSide.toFloat() / maxOf(b.width, b.height)
        if (s >= 1f) return b
        return Bitmap.createScaledBitmap(b, (b.width * s).roundToInt(), (b.height * s).roundToInt(), true)
            .also { if (it !== b) b.recycle() }
    }
}
