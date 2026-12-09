package app.omibolite.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils

/**
 * Draws a rendered [QrCode] (and optional caption) into a bitmap. Used for both
 * the on-screen preview and the image sent to the pin, so they always match.
 */
object QrImage {

    private const val MAX_TEXT_PX = 26f
    private const val MIN_TEXT_PX = 14f

    fun bitmap(qr: QrCode.Result.Ok, caption: String): Bitmap {
        val bmp = Bitmap.createBitmap(qr.size, qr.size, Bitmap.Config.ARGB_8888)
        bmp.setPixels(qr.pixels, 0, qr.size, 0, 0, qr.size, qr.size)
        val box = qr.captionBox
        val label = caption.trim()
        if (box == null || label.isEmpty()) return bmp

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = Color.BLACK
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val maxWidth = box.maxTextWidth.toFloat()
        // Largest size that fits the band; below the minimum, ellipsize instead.
        var size = MAX_TEXT_PX.coerceAtMost(box.height * 0.8f)
        paint.textSize = size
        while (size > MIN_TEXT_PX && paint.measureText(label) > maxWidth) {
            size -= 1f
            paint.textSize = size
        }
        val text = TextUtils.ellipsize(label, paint, maxWidth, TextUtils.TruncateAt.END).toString()

        val fm = paint.fontMetrics
        val baseline = box.top + (box.height - (fm.descent - fm.ascent)) / 2f - fm.ascent
        Canvas(bmp).drawText(text, qr.size / 2f, baseline, paint)
        return bmp
    }
}
