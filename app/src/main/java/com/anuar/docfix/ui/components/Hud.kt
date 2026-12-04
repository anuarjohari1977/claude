package com.anuar.docfix.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anuar.docfix.ui.theme.Mono
import com.anuar.docfix.ui.theme.Neon

/** Latar futuristik: grid neon, cahaya radial & garisan imbasan bergerak. */
@Composable
fun FuturisticBackground(content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "bg")
    val scan by t.animateFloat(0f, 1f, infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "scan")
    Box(
        Modifier
            .fillMaxSize()
            .background(Neon.Bg)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(Neon.Violet.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.1f, size.height * 0.05f),
                        radius = size.maxDimension * 0.6f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(Neon.Cyan.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.95f, size.height * 0.9f),
                        radius = size.maxDimension * 0.5f
                    )
                )
                val step = 32.dp.toPx()
                val grid = Neon.Cyan.copy(alpha = 0.05f)
                var x = 0f
                while (x < size.width) { drawLine(grid, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
                var y = 0f
                while (y < size.height) { drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f); y += step }
                val sy = scan * size.height
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Neon.Cyan.copy(alpha = 0.07f), Color.Transparent),
                        startY = sy - 70f, endY = sy + 70f
                    ),
                    topLeft = Offset(0f, sy - 70f), size = Size(size.width, 140f)
                )
            },
        content = content
    )
}

@Composable
fun GlowText(text: String, size: TextUnit = 18.sp, color: Color = Neon.Cyan, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = size, letterSpacing = 2.sp, color = color,
            shadow = Shadow(color.copy(alpha = 0.85f), Offset.Zero, 18f)
        )
    )
}

@Composable
fun SectionLabel(text: String, color: Color = Neon.Cyan) {
    Text(text, color = color, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.5.sp)
}

/** Kad gaya HUD dengan sempadan neon dan bracket penjuru. */
@Composable
fun HudCard(
    modifier: Modifier = Modifier,
    accent: Color = Neon.Cyan,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    val a = if (selected) 1f else 0.5f
    Column(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Neon.PanelHi.copy(alpha = 0.92f), Neon.Panel.copy(alpha = 0.92f))))
            .border(
                if (selected) 2.dp else 1.dp,
                Brush.linearGradient(listOf(accent.copy(alpha = a), accent.copy(alpha = a * 0.12f), accent.copy(alpha = a * 0.7f))),
                shape
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .drawWithContent {
                drawContent()
                val l = 12.dp.toPx(); val w = 2.dp.toPx(); val i = 5.dp.toPx()
                val c = accent.copy(alpha = if (selected) 1f else 0.85f)
                val r = size.width - i; val b = size.height - i
                drawLine(c, Offset(i, i), Offset(i + l, i), w); drawLine(c, Offset(i, i), Offset(i, i + l), w)
                drawLine(c, Offset(r, i), Offset(r - l, i), w); drawLine(c, Offset(r, i), Offset(r, i + l), w)
                drawLine(c, Offset(i, b), Offset(i + l, b), w); drawLine(c, Offset(i, b), Offset(i, b - l), w)
                drawLine(c, Offset(r, b), Offset(r - l, b), w); drawLine(c, Offset(r, b), Offset(r, b - l), w)
            }
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun NeonButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color = Neon.Cyan,
    filled: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val a = if (enabled) accent else Neon.Dim.copy(alpha = 0.6f)
    val fg = if (filled) Neon.Bg else a
    Row(
        modifier
            .clip(shape)
            .background(if (filled) a.copy(alpha = 0.92f) else a.copy(alpha = 0.10f))
            .border(1.dp, a.copy(alpha = 0.85f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 7.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(if (compact) 15.dp else 18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text, color = fg, fontFamily = Mono, fontWeight = FontWeight.Bold,
            fontSize = if (compact) 11.sp else 13.sp, letterSpacing = 1.sp, maxLines = 1
        )
    }
}

@Composable
fun NeonChip(text: String, selected: Boolean, accent: Color = Neon.Cyan, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.9f) else Color.Transparent)
            .border(1.dp, accent.copy(alpha = if (selected) 1f else 0.5f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        color = if (selected) Neon.Bg else accent,
        fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1
    )
}

@Composable
fun TagPill(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        color = color, fontFamily = Mono, fontWeight = FontWeight.Bold, fontSize = 10.sp, maxLines = 1
    )
}

@Composable
fun HudTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Neon.Cyan)
                }
            }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                GlowText(title, 17.sp)
                if (subtitle != null) {
                    Text(subtitle, color = Neon.Dim, fontSize = 11.sp, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
        }
        Box(
            Modifier.fillMaxWidth().height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, Neon.Cyan, Neon.Magenta, Color.Transparent)))
        )
    }
}

@Composable
fun BusyBar(message: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            color = Neon.Cyan, trackColor = Neon.Panel
        )
        Spacer(Modifier.height(4.dp))
        Text("» $message", color = Neon.Cyan, fontFamily = Mono, fontSize = 11.sp)
    }
}

@Composable
fun neonFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Neon.Cyan,
    unfocusedBorderColor = Neon.Cyan.copy(alpha = 0.35f),
    focusedTextColor = Neon.Text,
    unfocusedTextColor = Neon.Text,
    cursorColor = Neon.Cyan,
    focusedContainerColor = Neon.Bg.copy(alpha = 0.6f),
    unfocusedContainerColor = Neon.Bg.copy(alpha = 0.6f),
    focusedLabelColor = Neon.Cyan,
    unfocusedLabelColor = Neon.Dim,
    focusedPlaceholderColor = Neon.Dim,
    unfocusedPlaceholderColor = Neon.Dim
)
