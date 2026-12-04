package app.omibolite.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.omibolite.media.CropSpec
import kotlin.math.roundToInt

/**
 * Square viewport showing exactly the region that will be sent, with a circular
 * mask matching the pin's round display. Pinch to zoom, drag to pan.
 */
@Composable
fun CircularCropper(
    bitmap: Bitmap,
    crop: CropSpec,
    onCropChange: (CropSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val currentCrop = rememberUpdatedState(crop)
    val w = bitmap.width
    val h = bitmap.height
    val short = minOf(w, h)

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            // Keyed on size, not on the bitmap, so an animated preview swapping
            // frames doesn't restart a pinch or drag that's in progress.
            .pointerInput(w, h) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val c = currentCrop.value
                    val viewport = size.width.toFloat()
                    val sidePx = c.sideFraction * short
                    val pxPerDp = sidePx / viewport // source px per screen px
                    val newSide = (c.sideFraction / zoom).coerceIn(CropSpec.MIN_SIDE, 1f)
                    val next = CropSpec(
                        centerX = c.centerX - pan.x * pxPerDp / w,
                        centerY = c.centerY - pan.y * pxPerDp / h,
                        sideFraction = newSide,
                    ).clamped(w, h)
                    onCropChange(next)
                }
            },
    ) {
        val r = crop.toPixels(w, h)
        val viewport = size.width
        drawImage(
            image = image,
            srcOffset = IntOffset(r.left, r.top),
            srcSize = IntSize(r.side, r.side),
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(viewport.roundToInt(), viewport.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
        // Dim the corners the round display can't show.
        val mask = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
            addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, Size(viewport, viewport)))
        }
        drawPath(mask, Color.Black.copy(alpha = 0.65f))
        drawCircle(
            color = Color.White.copy(alpha = 0.8f),
            radius = viewport / 2f - 1f,
            style = Stroke(width = 2f),
        )
    }
}
