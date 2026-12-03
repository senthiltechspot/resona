package app.resona.audio

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Dark "soft UI" (neumorphic) palette for the equalizer. Every control is painted in [Surface]; the
 * two offset shadows — a dark one away from the light, a lighter one toward it — are what give a
 * flat shape the look of being pressed out of, or carved into, the panel.
 */
object Neu {
    val Surface = Color(0xFF222630)
    val Shadow = Color(0xFF12141A)
    val Highlight = Color(0xFF313743)
    val Groove = Color(0xFF14161D)
    val Accent = app.resona.core.designsystem.ResonaTokens.Dark.accent
    val AccentSoft = app.resona.core.designsystem.ResonaTokens.Dark.accentContainer
    val TextBright = Color(0xFFE7ECF3)
    val TextMuted = Color(0xFF7E8796)
}

private fun DrawScope.shadowedRoundRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float,
    dx: Float,
    dy: Float,
    blur: Float,
    shadowColor: Color,
    fill: Color,
) {
    drawIntoCanvas { canvas ->
        val paint = Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            color = fill.toArgb()
            clearShadowLayer()
            setShadowLayer(blur.coerceAtLeast(0.1f), dx, dy, shadowColor.toArgb())
        }
        canvas.nativeCanvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }
}

/** Raised: light from the top-left, shadow to the bottom-right. */
fun DrawScope.neuRaisedRoundRect(
    topLeft: Offset,
    size: Size,
    radius: Float,
    depth: Float,
    fill: Color = Neu.Surface,
) {
    val (l, t) = topLeft
    val r = l + size.width
    val b = t + size.height
    shadowedRoundRect(l, t, r, b, radius, depth, depth, depth * 1.7f, Neu.Shadow, fill)
    shadowedRoundRect(l, t, r, b, radius, -depth, -depth, depth * 1.7f, Neu.Highlight, fill)
}

fun DrawScope.neuRaisedCircle(center: Offset, radius: Float, depth: Float, fill: Color = Neu.Surface) {
    neuRaisedRoundRect(
        Offset(center.x - radius, center.y - radius),
        Size(radius * 2, radius * 2),
        radius,
        depth,
        fill,
    )
}

/** Inset: the channel looks carved in — dark on the inner top-left, light on the inner bottom-right. */
fun DrawScope.neuInsetRoundRect(
    topLeft: Offset,
    size: Size,
    radius: Float,
    depth: Float,
    fill: Color = Neu.Groove,
) {
    val (l, t) = topLeft
    val r = l + size.width
    val b = t + size.height
    val clip = Path().apply { addRoundRect(RoundRect(Rect(topLeft, size), CornerRadius(radius))) }
    drawPath(clip, fill)
    clipPath(clip) {
        drawIntoCanvas { canvas ->
            val paint = Paint().asFrameworkPaint().apply {
                isAntiAlias = true
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = depth * 3f
                color = fill.toArgb()
            }
            paint.clearShadowLayer()
            paint.setShadowLayer(depth * 2.6f, depth, depth, Neu.Shadow.toArgb())
            canvas.nativeCanvas.drawRoundRect(l - depth, t - depth, r + depth, b + depth, radius, radius, paint)
            paint.clearShadowLayer()
            paint.setShadowLayer(depth * 2.6f, -depth, -depth, Neu.Highlight.toArgb())
            canvas.nativeCanvas.drawRoundRect(l - depth, t - depth, r + depth, b + depth, radius, radius, paint)
        }
    }
}

/** Convenience modifier: paint a raised soft-UI background behind the content. */
fun Modifier.neuRaised(corner: Dp = 20.dp, depth: Dp = 6.dp, fill: Color = Neu.Surface): Modifier =
    drawBehind {
        neuRaisedRoundRect(Offset.Zero, size, corner.toPx(), depth.toPx(), fill)
    }.padding(0.dp)

/** Convenience modifier: paint a carved-in soft-UI channel behind the content. */
fun Modifier.neuInset(corner: Dp = 20.dp, depth: Dp = 5.dp, fill: Color = Neu.Groove): Modifier =
    drawBehind {
        neuInsetRoundRect(Offset.Zero, size, corner.toPx(), depth.toPx(), fill)
    }

val NeuPillShape = RoundedCornerShape(percent = 50)
