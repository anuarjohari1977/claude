package com.anuar.docfix.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * Latar bergaya papan pemuka: gelap dengan "cahaya" hijau kabur yang bergerak perlahan.
 * (Kecerunan jejari dilukis terus — ringan, tanpa kesan kabur yang berat.)
 */
@Composable
fun FuturisticBackground(content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "bg")
    val p by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(26000, easing = LinearEasing)), label = "p")
    Box(
        Modifier
            .fillMaxSize()
            .background(Neon.Bg)
            .drawBehind {
                val w = size.width
                val h = size.height
                val m = size.maxDimension
                fun blob(cx: Float, cy: Float, r: Float, c: Color) =
                    drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
                blob(w * (0.22f + 0.10f * cos(p)), h * (0.18f + 0.06f * sin(p)), m * 0.55f, Color(0x332E7D4F))
                blob(w * (0.85f + 0.08f * sin(p * 1.3f)), h * (0.35f + 0.10f * cos(p * 0.7f)), m * 0.45f, Color(0x261F6B45))
                blob(w * (0.55f + 0.12f * cos(p * 0.8f + 1f)), h * (0.92f + 0.05f * sin(p)), m * 0.50f, Color(0x2A3A8F5C))
                blob(w * (0.05f + 0.06f * sin(p * 1.1f)), h * (0.75f), m * 0.35f, Color(0x1A7EE2A0))
                // vignette lembut
                drawRect(Brush.verticalGradient(listOf(Color(0x00000000), Color(0x66000000)), startY = h * 0.55f, endY = h))
            },
        content = content
    )
}

/** Gaya kad kaca: isi lutsinar + garis tepi cerah halus. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), accent: Color? = null, strong: Boolean = false): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(if (strong) Neon.GlassHi else Neon.Glass, Color(0x08FFFFFF))))
    .background(Neon.Panel.copy(alpha = 0.55f))
    .border(
        1.dp,
        Brush.linearGradient(
            listOf(
                (accent ?: Color.White).copy(alpha = if (accent != null) 0.55f else 0.16f),
                Color.White.copy(alpha = 0.04f),
                (accent ?: Color.White).copy(alpha = if (accent != null) 0.25f else 0.08f)
            )
        ),
        shape
    )

/** Animasi masuk berperingkat (pudar + naik + jelas), seperti kad dalam papan pemuka. */
fun Modifier.enterAnim(index: Int = 0): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(60L * index)
        a.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 36f
        scaleX = 0.97f + 0.03f * a.value
        scaleY = 0.97f + 0.03f * a.value
    }
}

/** Kesan tekan: butang mengecil sedikit. */
private fun Modifier.pressScale(source: MutableInteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.95f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    scale(s)
}

@Composable
fun GlowText(text: String, size: TextUnit = 18.sp, color: Color = Neon.Text, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = size, letterSpacing = 0.2.sp, color = color)
    )
}

@Composable
fun SectionLabel(text: String, color: Color = Neon.Cyan) {
    Text(text, color = color.copy(alpha = 0.9f), fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, letterSpacing = 0.8.sp)
}

/** Kad kaca (nama dikekalkan untuk keserasian). */
@Composable
fun HudCard(
    modifier: Modifier = Modifier,
    accent: Color = Neon.Cyan,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressScale(src) else Modifier)
            .glass(shape, if (selected) accent else null, strong = selected)
            .then(if (onClick != null) Modifier.clickable(interactionSource = src, indication = LocalIndication.current, onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content
    )
}

/** Butang pil: diisi (hijau pudina) atau lutsinar bergaris. */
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
    val src = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val a = if (enabled) accent else Neon.Dim.copy(alpha = 0.5f)
    val fg = if (filled) Color(0xFF07130D) else a
    Row(
        modifier
            .pressScale(src)
            .clip(shape)
            .background(if (filled) a else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (filled) Color.Transparent else a.copy(alpha = 0.45f), shape)
            .clickable(enabled = enabled, interactionSource = src, indication = LocalIndication.current, onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 18.dp, vertical = if (compact) 7.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(if (compact) 15.dp else 18.dp))
            if (text.isNotEmpty()) Spacer(Modifier.width(6.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text, color = fg, fontFamily = Mono, fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 12.sp else 14.sp, maxLines = 1
            )
        }
    }
}

/** Cip pil (tab bersegmen). */
@Composable
fun NeonChip(text: String, selected: Boolean, accent: Color = Neon.Cyan, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) accent else Color.White.copy(alpha = 0.05f), tween(260), label = "chipbg")
    val fg by animateColorAsState(if (selected) Color(0xFF07130D) else Neon.Text.copy(alpha = 0.85f), tween(260), label = "chipfg")
    val shape = RoundedCornerShape(50)
    Text(
        text,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) Color.Transparent else Color.White.copy(alpha = 0.10f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 6.dp),
        color = fg, fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, maxLines = 1
    )
}

@Composable
fun TagPill(text: String, color: Color) {
    Text(
        text,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        color = color, fontFamily = Mono, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, maxLines = 1
    )
}

/** Pengepala skrin: tajuk besar + subtajuk, butang kembali bulat kaca. */
@Composable
fun HudTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(40.dp).glass(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = Neon.Text, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title.lowercase().replaceFirstChar { it.uppercase() }, color = Neon.Text, fontFamily = Mono,
                fontWeight = FontWeight.SemiBold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (subtitle != null) {
                Text(subtitle, color = Neon.Dim, fontSize = 12.sp, fontFamily = Mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
fun BusyBar(message: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            color = Neon.Cyan, trackColor = Color.White.copy(alpha = 0.06f)
        )
        Spacer(Modifier.height(4.dp))
        Text(message, color = Neon.Cyan, fontFamily = Mono, fontSize = 12.sp)
    }
}

@Composable
fun neonFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Neon.Cyan,
    unfocusedBorderColor = Color.White.copy(alpha = 0.12f),
    focusedTextColor = Neon.Text,
    unfocusedTextColor = Neon.Text,
    cursorColor = Neon.Cyan,
    focusedContainerColor = Color.White.copy(alpha = 0.05f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.03f),
    focusedLabelColor = Neon.Cyan,
    unfocusedLabelColor = Neon.Dim,
    focusedPlaceholderColor = Neon.Dim,
    unfocusedPlaceholderColor = Neon.Dim
)
