package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun WeatherIcon(code: Int) {
    Canvas(Modifier.size(52.dp)) {
        val unit = size.minDimension / 64f
        val outline = Color(0xff496b79)
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            if (code in 0..2) {
                val centre = if (code == 0) Offset(32f, 32f) else Offset(23f, 22f)
                val gold = Color(0xffbc7725)
                repeat(8) { i ->
                    val angle = Math.PI * i / 4
                    val ray = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    drawLine(gold, centre + ray * 16f, centre + ray * 20f, 2.6f, StrokeCap.Round)
                }
                drawCircle(Color(0xffffca65), 12f, centre)
                drawCircle(gold, 12f, centre, style = Stroke(2f))
            }
            if (code != 0) {
                val cloud = Path().apply {
                    moveTo(15f, 41f)
                    cubicTo(2f, 40f, 3f, 23f, 17f, 22f)
                    cubicTo(20f, 6f, 44f, 7f, 48f, 23f)
                    cubicTo(62f, 22f, 64f, 41f, 50f, 41f)
                    close()
                }
                drawPath(cloud, if (code in 1..3) Color(0xffeef5f7) else Color(0xffbbd0db))
                drawPath(cloud, outline, style = Stroke(2.6f))
            }
            when (code) {
                45, 48 -> for (y in listOf(48f, 54f)) {
                    drawLine(outline, Offset(14f, y), Offset(48f, y), 2.6f, StrokeCap.Round)
                }
                in 51..67, in 80..82 -> for (x in listOf(20f, 33f, 46f)) {
                    drawLine(Color(0xff387ea0), Offset(x, 46f), Offset(x - 4, 54f), 3f, StrokeCap.Round)
                }
                in 71..77, 85, 86 -> for (x in listOf(18f, 32f, 46f)) {
                    val centre = Offset(x, 51f)
                    repeat(3) { i ->
                        val angle = Math.PI * i / 3
                        val arm = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * 4f
                        drawLine(outline, centre - arm, centre + arm, 2f, StrokeCap.Round)
                    }
                }
                in 95..99 -> drawPath(Path().apply {
                    moveTo(32f, 36f); lineTo(42f, 36f); lineTo(35f, 46f)
                    lineTo(42f, 46f); lineTo(26f, 61f); lineTo(30f, 49f)
                    lineTo(23f, 49f); close()
                }, Color(0xffb4771d))
            }
        }
    }
}
