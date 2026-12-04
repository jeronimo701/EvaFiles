package app.evafiles.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import kotlin.math.min

/** Lightweight chibi Eva badge. Pure vector, no asset or network dependency. */
@Composable
fun EvaMark(modifier: Modifier = Modifier) {
    val ink = Color(0xFF29233E)
    val hair = Color(0xFF443657)
    val violet = Color(0xFF9E75E9)
    val pupil = Color(0xFF6751A6)
    val skin = Color(0xFFF2C7AD)
    val warm = Color(0xFFE8A590)
    val cream = Color(0xFFFFF1E2)
    val darkPink = Color(0xFFB37083)

    Canvas(modifier.size(56.dp)) {
        val unit = min(size.width, size.height) / 96f
        if (unit <= 0f) return@Canvas
        val dx = (size.width - 96f * unit) * .5f
        val dy = (size.height - 96f * unit) * .5f
        withTransform({
            translate(dx, dy)
            scale(unit, unit, pivot = Offset.Zero)
        }) {
            fun figure(color: Color, block: Path.() -> Unit) {
                drawPath(Path().apply(block).apply { close() }, color)
            }
            drawCircle(Color(0xFFE8DFFC), 43f, Offset(48f, 49f))
            drawCircle(Color(0xFFCDB8F7), 38f, Offset(48f, 49f), style = Stroke(1.3f))
            // Headphone ears and contrasting inner fabric.
            figure(ink) { moveTo(24f, 38f); lineTo(18f, 13f); quadraticBezierTo(18f, 10f, 23f, 12f); lineTo(40f, 28f) }
            figure(ink) { moveTo(57f, 28f); lineTo(75f, 12f); quadraticBezierTo(79f, 10f, 79f, 15f); lineTo(72f, 39f) }
            figure(violet) { moveTo(26f, 32f); lineTo(23f, 16f); lineTo(35f, 27f) }
            figure(violet) { moveTo(61f, 27f); lineTo(74f, 16f); lineTo(69f, 33f) }
            // Waves and two short braided ends.
            figure(ink) {
                moveTo(48f, 22f); cubicTo(24f, 22f, 17f, 40f, 20f, 59f)
                cubicTo(13f, 68f, 22f, 83f, 33f, 81f); cubicTo(43f, 85f, 58f, 85f, 65f, 80f)
                cubicTo(80f, 84f, 83f, 68f, 76f, 59f); cubicTo(80f, 35f, 67f, 23f, 48f, 22f)
            }
            drawCircle(hair, 6f, Offset(26f, 71f))
            drawCircle(hair, 6f, Offset(70f, 71f))
            drawCircle(hair, 5f, Offset(28f, 78f))
            drawCircle(hair, 5f, Offset(68f, 78f))
            drawLine(violet, Offset(25f, 78f), Offset(31f, 78f), 2f, StrokeCap.Round)
            drawLine(violet, Offset(65f, 78f), Offset(71f, 78f), 2f, StrokeCap.Round)
            figure(skin) {
                moveTo(25f, 45f); cubicTo(31f, 34f, 65f, 32f, 71f, 46f)
                cubicTo(73f, 54f, 68f, 72f, 57f, 76f); cubicTo(52f, 79f, 44f, 79f, 39f, 76f)
                cubicTo(29f, 72f, 24f, 62f, 25f, 45f)
            }
            figure(hair) {
                moveTo(24f, 52f); cubicTo(19f, 35f, 32f, 25f, 48f, 26f)
                cubicTo(65f, 24f, 78f, 39f, 71f, 54f); quadraticBezierTo(67f, 44f, 59f, 42f)
                quadraticBezierTo(52f, 50f, 39f, 49f); quadraticBezierTo(44f, 44f, 45f, 39f)
                quadraticBezierTo(39f, 46f, 24f, 52f)
            }
            figure(violet) {
                moveTo(29f, 47f); quadraticBezierTo(26f, 37f, 42f, 30f)
                quadraticBezierTo(35f, 37f, 34f, 45f)
            }
            figure(violet) {
                moveTo(58f, 29f); quadraticBezierTo(72f, 32f, 73f, 47f)
                quadraticBezierTo(69f, 41f, 65f, 39f); quadraticBezierTo(64f, 34f, 58f, 29f)
            }
            // Cups stay legible even when reduced to a tiny header mark.
            for (x in listOf(20f, 76f)) {
                drawRoundRect(ink, Offset(x - 4.9f, 47f), Size(9.8f, 15f), androidx.compose.ui.geometry.CornerRadius(4.8f))
                drawRoundRect(violet, Offset(x - 3f, 49f), Size(6f, 10.7f), androidx.compose.ui.geometry.CornerRadius(3f))
            }
            for (x in listOf(37f, 59f)) {
                drawOval(ink, Offset(x - 4.7f, 52.5f), Size(9.4f, 10.4f))
                drawOval(pupil, Offset(x - 3.4f, 55f), Size(6.8f, 6.7f))
                drawCircle(cream, 1.3f, Offset(x - 1.1f, 55.7f))
                drawOval(warm, Offset(x - 5.5f, 63.1f), Size(11f, 3.6f))
                drawCircle(darkPink, .88f, Offset(x - 2.5f, 63.8f))
                drawCircle(darkPink, .8f, Offset(x + 1f, 64.8f))
                drawCircle(darkPink, .72f, Offset(x + 3.5f, 63.5f))
            }
            drawPath(Path().apply {
                moveTo(44.2f, 68.7f); quadraticBezierTo(48f, 72.7f, 52f, 68.7f)
            }, ink, style = Stroke(1.45f, cap = StrokeCap.Round))
        }
    }
}
