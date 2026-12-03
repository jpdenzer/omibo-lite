package app.omibolite.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream

object ImageProcessor {

    /** Decodes [uri] upright (EXIF applied) with its longer edge at most [maxSide]. */
    fun load(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(resolver, uri)
            return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = maxSide.toFloat() / maxOf(w, h)
                if (scale < 1f) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }
            ?: error("Unsupported image")
        val rotation = resolver.openInputStream(uri).use { s ->
            s?.let { ExifInterface(it).rotationDegrees } ?: 0
        }
        if (rotation == 0) return bmp
        val m = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true).also { if (it !== bmp) bmp.recycle() }
    }

    /** Crops [source] per [crop] and scales to [size] x [size]. */
    fun render(source: Bitmap, crop: CropSpec, size: Int = PinDisplay.SIZE, reuse: Bitmap? = null): Bitmap {
        val r = crop.toPixels(source.width, source.height)
        val out = reuse?.takeIf { it.width == size && it.height == size && it.isMutable }
            ?: Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(
            source,
            Rect(r.left, r.top, r.left + r.side, r.top + r.side),
            Rect(0, 0, size, size),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        return out
    }

    fun encodeJpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream(64 * 1024).also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

    /** Full pipeline for stills: 360x360 JPEG at maximum quality, as the reference app sends. */
    fun processStill(context: Context, uri: Uri, crop: CropSpec): ByteArray {
        val src = load(context, uri)
        val out = render(src, crop)
        return encodeJpeg(out, 100).also {
            src.recycle()
            out.recycle()
        }
    }
}
