package com.anuar.docfix.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

/** Nombor yang "mengira naik" apabila dipaparkan atau berubah. */
@Composable
fun AnimatedNumber(value: Int, size: TextUnit = 34.sp, color: Color = Neon.Text, suffix: String = "") {
    val a = remember { Animatable(0f) }
    LaunchedEffect(value) { a.animateTo(value.toFloat(), tween(900, easing = FastOutSlowInEasing)) }
    Text(
        "%,d".format(a.value.toInt()) + suffix, color = color, fontFamily = Mono,
        fontWeight = FontWeight.SemiBold, fontSize = size
    )
}

/** Carta bar menegak; bar membesar dari bawah. Bar terakhir (hari ini) ditonjolkan. */
@Composable
fun AnimatedBars(
    values: List<Int>,
    modifier: Modifier = Modifier,
    labels: List<String> = emptyList(),
    color: Color = Neon.Cyan
) {
    val grow = remember { Animatable(0f) }
    LaunchedEffect(values) { grow.snapTo(0f); grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val bw = slot * 0.55f
            // garis grid
            for (g in 1..3) {
                val y = size.height * g / 4f
                drawLine(Color.White.copy(alpha = 0.05f), Offset(0f, y), Offset(size.width, y), 1f)
            }
            values.forEachIndexed { i, v ->
                val h = (size.height * v / max * grow.value).coerceAtLeast(3f)
                val x = i * slot + (slot - bw) / 2
                val last = i == values.lastIndex
                drawRoundRect(
                    if (last) Brush.verticalGradient(listOf(color, color.copy(alpha = 0.55f)))
                    else Brush.verticalGradient(listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.18f))),
                    Offset(x, size.height - h), Size(bw, h), CornerRadius(bw / 2.5f)
                )
            }
        }
        if (labels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                labels.forEach {
                    Text(it, color = Neon.Dim, fontSize = 9.sp, fontFamily = Mono, modifier = Modifier.weight(1f), maxLines = 1)
                }
            }
        }
    }
}

/** Garis trend dengan isian kecerunan; dilukis dari kiri ke kanan. */
@Composable
fun Sparkline(values: List<Int>, modifier: Modifier = Modifier, color: Color = Neon.Cyan) {
    val draw = remember { Animatable(0f) }
    LaunchedEffect(values) { draw.snapTo(0f); draw.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
        val stepX = size.width / (values.size - 1)
        val pts = values.mapIndexed { i, v -> Offset(i * stepX, size.height - (v / max) * size.height * 0.85f - size.height * 0.05f) }
        val upto = (pts.size - 1) * draw.value
        val line = Path()
        val fill = Path()
        line.moveTo(pts[0].x, pts[0].y); fill.moveTo(pts[0].x, size.height); fill.lineTo(pts[0].x, pts[0].y)
        var lastPt = pts[0]
        for (i in 1 until pts.size) {
            if (i - 1 > upto) break
            val f = (upto - (i - 1)).coerceIn(0f, 1f)
            val p0 = pts[i - 1]
            val p1 = Offset(p0.x + (pts[i].x - p0.x) * f, p0.y + (pts[i].y - p0.y) * f)
            val mid = (p0.x + p1.x) / 2
            line.cubicTo(mid, p0.y, mid, p1.y, p1.x, p1.y)
            fill.cubicTo(mid, p0.y, mid, p1.y, p1.x, p1.y)
            lastPt = p1
        }
        fill.lineTo(lastPt.x, size.height); fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
        drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, 4.dp.toPx(), lastPt)
        drawCircle(color.copy(alpha = 0.25f), 9.dp.toPx(), lastPt)
    }
}

/** Cincin peratus beranimasi dengan teks di tengah. */
@Composable
fun RingProgress(fraction: Float, modifier: Modifier = Modifier, color: Color = Neon.Cyan, label: String = "") {
    val a = remember { Animatable(0f) }
    LaunchedEffect(fraction) { a.animateTo(fraction.coerceIn(0f, 1f), tween(1100, easing = FastOutSlowInEasing)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = size.minDimension * 0.10f
            val d = size.minDimension - sw
            val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
            drawArc(Color.White.copy(alpha = 0.07f), 0f, 360f, false, tl, Size(d, d), style = Stroke(sw))
            drawArc(color, -90f, 360f * a.value, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${(a.value * 100).toInt()}%", color = Neon.Text, fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
            if (label.isNotEmpty()) Text(label, color = Neon.Dim, fontFamily = Mono, fontSize = 10.sp)
        }
    }
}
