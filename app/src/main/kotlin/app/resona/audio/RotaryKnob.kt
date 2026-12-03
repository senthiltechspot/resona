package app.resona.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private const val SWEEP = 260f
private const val START_ANGLE = 140f

/**
 * A soft-UI rotary. The dial is raised out of the panel, an accent arc sits in a carved groove near
 * the rim, and a raised marker rides the groove. Drag anywhere on the dial — up / right raises the
 * value, down / left lowers it — and the gesture is consumed so a parent never steals it.
 */
@Composable
fun RotaryKnob(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dialSize: Dp = 118.dp,
) {
    val v = rememberUpdatedState(value)
    val cb = rememberUpdatedState(onValueChange)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(
                Modifier
                    .size(dialSize)
                    .dpadAdjustable(CircleShape, enabled) { d -> cb.value((v.value + d * 0.05f).coerceIn(0f, 1f)) }
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectDragGestures { change, drag ->
                            change.consume()
                            cb.value((v.value + (drag.x - drag.y) / 260f).coerceIn(0f, 1f))
                        }
                    },
            ) {
                val center = Offset(size.width / 2, size.height / 2)
                val bodyR = size.minDimension / 2 - 6.dp.toPx()
                // Raised dial body.
                neuRaisedCircle(center, bodyR, depth = 7.dp.toPx())
                // Carved groove for the arc.
                val grooveR = bodyR - 10.dp.toPx()
                val grooveStroke = 12.dp.toPx()
                drawArc(
                    color = Neu.Groove,
                    startAngle = START_ANGLE,
                    sweepAngle = SWEEP,
                    useCenter = false,
                    topLeft = Offset(center.x - grooveR, center.y - grooveR),
                    size = Size(grooveR * 2, grooveR * 2),
                    style = Stroke(grooveStroke, cap = StrokeCap.Round),
                )
                // Accent fill.
                drawArc(
                    color = if (enabled) Neu.Accent else Neu.TextMuted,
                    startAngle = START_ANGLE,
                    sweepAngle = SWEEP * value,
                    useCenter = false,
                    topLeft = Offset(center.x - grooveR, center.y - grooveR),
                    size = Size(grooveR * 2, grooveR * 2),
                    style = Stroke(grooveStroke - 4.dp.toPx(), cap = StrokeCap.Round),
                )
                // Raised marker on the groove.
                val a = Math.toRadians((START_ANGLE + SWEEP * value).toDouble())
                val marker = Offset(
                    center.x + (grooveR * cos(a)).toFloat(),
                    center.y + (grooveR * sin(a)).toFloat(),
                )
                neuRaisedCircle(marker, 7.dp.toPx(), depth = 3.dp.toPx())
                if (enabled) drawCircle(Neu.Accent, 3.dp.toPx(), marker)
            }
            Text(
                "${(value * 100).toInt()}",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = if (enabled) Neu.TextBright else Neu.TextMuted,
            )
        }
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = Neu.TextMuted,
        )
    }
}
