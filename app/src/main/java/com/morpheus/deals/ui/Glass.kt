@file:OptIn(ExperimentalTextApi::class)

package com.morpheus.deals.ui

import android.graphics.BlurMaskFilter
import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.morpheus.deals.data.StoreId

// ───────────────────────── Background ─────────────────────────

/** Slow-drifting aurora light over a deep-space gradient, with a faint tech grid. */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val t = if (Look.live) {
        val tr = rememberInfiniteTransition(label = "aurora")
        val v by tr.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
            label = "drift",
        )
        v
    } else 0.35f

    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0C1036), Palette.Void, Color(0xFF02030A)))),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        renderEffect = BlurEffect(70f, 70f, TileMode.Decal)
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            fun blob(cx: Float, cy: Float, r: Float, c: Color, a: Float) = drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = a * 0.35f), Color.Transparent), Offset(cx, cy), r),
                radius = r, center = Offset(cx, cy),
            )
            blob(w * (0.10f + 0.30f * t), h * 0.08f, w * 0.85f, Palette.Violet, 0.55f)
            blob(w * (1.00f - 0.35f * t), h * (0.30f + 0.08f * t), w * 0.75f, Palette.Cyan, 0.30f)
            blob(w * (0.20f + 0.45f * t), h * (0.78f - 0.08f * t), w * 0.85f, Palette.Rose, 0.20f)
            blob(w * 0.85f, h * 0.98f, w * 0.55f, Palette.Gold, 0.14f)
        }
        Canvas(Modifier.fillMaxSize()) {
            val step = 44.dp.toPx()
            val line = Color.White.copy(alpha = 0.028f)
            var x = 0f
            while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
            var y = 0f
            while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
            // Horizon glow line
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Palette.Violet.copy(alpha = 0.10f), Color.Transparent), 0f, size.height * 0.22f),
            )
        }
    }
}

// ───────────────────────── Glass ─────────────────────────

/**
 * Frosted glass: colored glow shadow, translucent tinted body, gradient rim light,
 * a soft diagonal reflection behind the content and a bright top edge.
 */
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(26.dp),
    glow: Color = Palette.Violet,
    elevation: Dp = 20.dp,
    strength: Float = 1f,
    base: Float = 0.55f,
): Modifier = this
    .drawBehind { drawOuterGlow(shape, glow, elevation) }
    .clip(shape)
    .background(Color(0xFF0B0F30).copy(alpha = base))
    .background(
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.14f * strength),
                Color.White.copy(alpha = 0.035f * strength),
                glow.copy(alpha = 0.10f * strength),
            ),
        ),
    )
    .drawBehind {
        // Reflection: a soft light streak across the upper-left of the pane…
        drawRect(
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.13f * strength), Color.Transparent),
                start = Offset(0f, 0f), end = Offset(size.width * 0.6f, size.height * 0.7f),
            ),
        )
        // …and a little depth toward the bottom edge.
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f)), size.height * 0.55f, size.height))
    }
    .border(
        1.dp,
        Brush.linearGradient(
            listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.07f), glow.copy(alpha = 0.55f)),
        ),
        shape,
    )
    .drawWithContent {
        drawContent()
        drawLine(
            Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.7f), Color.Transparent)),
            Offset(size.width * 0.12f, 1.2f), Offset(size.width * 0.88f, 1.2f), strokeWidth = 1.6f,
        )
    }

/**
 * Soft drop shadow + colored halo drawn only OUTSIDE the shape, so see-through glass
 * stays clear inside (a normal elevation shadow would show through as a dark box).
 */
private fun DrawScope.drawOuterGlow(shape: Shape, glow: Color, elevation: Dp) {
    if (elevation <= 0.dp || size.width <= 0f || size.height <= 0f) return
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawOuterGlow)) }
    val blur = elevation.toPx()
    val androidPath = path.asAndroidPath()
    clipPath(path, ClipOp.Difference) {
        drawIntoCanvas { c ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.color = android.graphics.Color.argb(140, 0, 0, 0)
            paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            c.nativeCanvas.save()
            c.nativeCanvas.translate(0f, blur * 0.45f)
            c.nativeCanvas.drawPath(androidPath, paint)
            c.nativeCanvas.restore()
            paint.color = glow.copy(alpha = 0.6f).toArgb()
            paint.maskFilter = BlurMaskFilter(blur * 0.85f, BlurMaskFilter.Blur.NORMAL)
            c.nativeCanvas.drawPath(androidPath, paint)
        }
    }
}

/** A light band that sweeps across the surface every few seconds. */
fun Modifier.shine(): Modifier = composed {
    if (!Look.live) return@composed this
    val tr = rememberInfiniteTransition(label = "shine")
    val p by tr.animateFloat(
        -0.6f, 1.6f,
        infiniteRepeatable(tween(2600, delayMillis = 2400, easing = FastOutSlowInEasing)),
        label = "sweep",
    )
    drawWithContent {
        drawContent()
        val x = size.width * p
        drawRect(
            Brush.linearGradient(
                listOf(Color.Transparent, Color.White.copy(alpha = 0.20f), Color.Transparent),
                start = Offset(x - size.width * 0.25f, 0f), end = Offset(x + size.width * 0.25f, size.height),
            ),
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    glow: Color = Palette.Violet,
    strength: Float = 1f,
    elevation: Dp = 20.dp,
    padding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .glass(glow = glow, strength = strength, elevation = elevation)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

// ───────────────────────── Text ─────────────────────────

@Composable
fun GradientText(text: String, style: TextStyle, brush: Brush, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(text, modifier = modifier, style = style.copy(brush = brush), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: @Composable (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Column(Modifier.weight(1f)) {
            GradientText(title, Type.screenTitle, TitleBrush)
            if (subtitle != null) Text(subtitle, style = Type.small, color = Palette.Sub)
        }
        trailing?.invoke()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Type.label, color = Palette.Faint, modifier = modifier.padding(top = 10.dp, start = 4.dp))
}

// ───────────────────────── Chips, dots, buttons ─────────────────────────

/** Glowing orb in the store's colors. */
@Composable
fun StoreDot(store: StoreId, size: Dp = 14.dp, dim: Boolean = false) {
    val (a, b) = storeColors(store)
    Box(
        Modifier
            .size(size)
            .shadow(if (dim) 0.dp else size * 0.6f, CircleShape, clip = false, ambientColor = a, spotColor = a)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(a.copy(alpha = if (dim) 0.35f else 1f), b.copy(alpha = if (dim) 0.35f else 1f))))
            .border(1.dp, Color.White.copy(alpha = if (dim) 0.15f else 0.5f), CircleShape),
    )
}

@Composable
fun StoreTag(store: StoreId, label: String, modifier: Modifier = Modifier, style: TextStyle = Type.small, color: Color = Palette.Sub) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StoreDot(store, 12.dp)
        Spacer(Modifier.width(8.dp))
        Text(label, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Small luminous pill. [pulse] makes it breathe. */
@Composable
fun Pill(text: String, brush: Brush, textColor: Color = Color(0xFF1B1200), pulse: Boolean = false) {
    val a = if (pulse && Look.live) {
        val tr = rememberInfiniteTransition(label = "pulse")
        val v by tr.animateFloat(0.45f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "a")
        v
    } else 0.8f
    Box(
        Modifier
            .shadow(10.dp * a, RoundedCornerShape(50), clip = false, ambientColor = Palette.Rose, spotColor = Palette.Rose)
            .clip(RoundedCornerShape(50))
            .background(brush)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(text.uppercase(), style = Type.label.copy(letterSpacing = 1.2.sp), color = textColor)
    }
}

@Composable
fun GlowButton(
    text: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    brush: Brush = GoldBrush,
    glow: Color = Palette.Gold,
    textColor: Color = Color(0xFF221700),
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .shadow(if (enabled) 18.dp else 0.dp, shape, clip = false, ambientColor = glow, spotColor = glow)
            .clip(shape)
            .background(if (enabled) brush else Brush.linearGradient(listOf(Color(0xFF3A3F6A), Color(0xFF2A2E55))))
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent), 0f, size.height * 0.5f))
            }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (enabled) textColor else Palette.Sub, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = Type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = if (enabled) textColor else Palette.Sub, maxLines = 1)
    }
}

/** Quiet glass pill button. */
@Composable
fun GlassButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Palette.Text, enabled: Boolean = true) {
    Row(
        modifier
            .glass(RoundedCornerShape(50), glow = Palette.Violet, elevation = 8.dp, strength = 0.9f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, style = Type.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = tint, maxLines = 1)
    }
}

@Composable
fun GlassIconButton(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = Palette.Text, glow: Color = Palette.Violet, size: Dp = 44.dp) {
    Box(
        Modifier
            .size(size)
            .glass(CircleShape, glow = glow, elevation = 10.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.48f))
    }
}

// ───────────────────────── Data viz ─────────────────────────

/** Glowing comparison bar. */
@Composable
fun PriceBar(fraction: Float, brush: Brush, glow: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.07f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0.04f, 1f))
                .height(8.dp)
                .shadow(8.dp, RoundedCornerShape(50), clip = false, ambientColor = glow, spotColor = glow)
                .clip(RoundedCornerShape(50))
                .background(brush),
        )
    }
}

/** Price history line with a glowing stroke and a gradient fill. */
@Composable
fun Sparkline(points: List<Int>, color: Color, modifier: Modifier = Modifier) {
    if (points.size < 2) return
    Canvas(modifier.fillMaxWidth().height(34.dp)) {
        val min = points.min().toFloat()
        val max = points.max().toFloat()
        val span = (max - min).takeIf { it > 0f } ?: 1f
        val stepX = size.width / (points.size - 1)
        fun y(v: Int) = size.height - 4f - (v - min) / span * (size.height - 8f)
        val line = Path().apply {
            points.forEachIndexed { i, v -> if (i == 0) moveTo(0f, y(v)) else lineTo(i * stepX, y(v)) }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.16f), Color.Transparent)))
        drawPath(line, color.copy(alpha = 0.35f), style = Stroke(width = 7f, cap = StrokeCap.Round))
        drawPath(line, color, style = Stroke(width = 2.5f, cap = StrokeCap.Round))
        drawCircle(Color.White, 4f, Offset(size.width, y(points.last())))
        drawCircle(color.copy(alpha = 0.5f), 9f, Offset(size.width, y(points.last())))
    }
}

@Composable
fun EmptyGlass(icon: ImageVector, title: String, body: String) {
    GlassCard(glow = Palette.Violet) {
        Icon(icon, contentDescription = null, tint = Palette.Gold, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(10.dp))
        Text(title, style = Type.title, color = Palette.Text)
        Spacer(Modifier.height(4.dp))
        Text(body, style = Type.body, color = Palette.Sub)
    }
}
