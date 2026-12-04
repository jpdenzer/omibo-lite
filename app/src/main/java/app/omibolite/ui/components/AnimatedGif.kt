package app.omibolite.ui.components

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import app.omibolite.media.GifDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Plays [gif] in a loop while this composable is on screen, decoding one frame
 * at a time on a background thread. Memory stays at two frame buffers however
 * long the GIF is. Starts with [firstFrame] until playback begins.
 *
 * Frames alternate between two bitmaps: the one being decoded into is never
 * the one currently displayed.
 */
@Composable
fun rememberAnimatedGif(gif: ByteArray, firstFrame: Bitmap): State<Bitmap> {
    val current = remember(gif) { mutableStateOf(firstFrame) }
    LaunchedEffect(gif) {
        val decoder = runCatching { GifDecoder(gif) }.getOrNull() ?: return@LaunchedEffect
        val w = decoder.width
        val h = decoder.height
        val buffers = Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }
        var flip = 0
        try {
            while (true) {
                var frames = 0
                for (frame in decoder.frames()) {
                    val started = SystemClock.uptimeMillis()
                    val target = buffers[flip]
                    withContext(Dispatchers.Default) {
                        ensureActive()
                        target.setPixels(frame.pixels, 0, w, 0, 0, w, h)
                    }
                    current.value = target // back on the main thread
                    flip = 1 - flip
                    frames++
                    delay((frame.delayMs - (SystemClock.uptimeMillis() - started)).coerceAtLeast(10))
                }
                if (frames <= 1) break // not animated (or unreadable): keep the still frame
            }
        } finally {
            current.value = firstFrame
        }
    }
    return current
}
