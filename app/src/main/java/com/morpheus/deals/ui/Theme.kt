package com.morpheus.deals.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.morpheus.deals.data.StoreId

/** Global switches. Screenshots turn [live] off so nothing animates or runs in the background. */
object Look {
    var live = true
}

object Palette {
    val Void = Color(0xFF04050D)
    val Deep = Color(0xFF0A0E2A)
    val Navy = Color(0xFF131846)
    val Panel = Color(0xFF151A44)
    val Gold = Color(0xFFF5C542)
    val GoldHi = Color(0xFFFFEDA8)
    val Amber = Color(0xFFFF9A2E)
    val Teal = Color(0xFF2EF2C8)
    val TealHi = Color(0xFFC6FFF2)
    val Cyan = Color(0xFF38C8FF)
    val Violet = Color(0xFF8B7CFF)
    val Rose = Color(0xFFFF4F8B)
    val Text = Color(0xFFF3F4FF)
    val Sub = Color(0xFFB0B4DC)
    val Faint = Color(0xFF7479A3)
    val Danger = Color(0xFFFF7070)
}

val GoldBrush = Brush.linearGradient(listOf(Palette.GoldHi, Palette.Gold, Palette.Amber))
val TealBrush = Brush.linearGradient(listOf(Palette.TealHi, Palette.Teal, Palette.Cyan))
val TitleBrush = Brush.linearGradient(listOf(Color.White, Color(0xFFDCDFFF), Color(0xFFA99CFF)))
val RoseBrush = Brush.linearGradient(listOf(Color(0xFFFFB3CF), Palette.Rose, Color(0xFFB44CFF)))

/** Each store's signature colors, for its glowing chip. Added stores get a stable color from their name. */
fun storeColors(store: StoreId): Pair<Color, Color> = when (store) {
    StoreId.COSTCO -> Color(0xFFE8213F) to Color(0xFF2F7BFF)
    StoreId.WALMART -> Color(0xFF2F8BFF) to Color(0xFFFFC220)
    StoreId.MEIJER -> Color(0xFFFF3B4E) to Color(0xFFFF8A3D)
    StoreId.CHIEF -> Color(0xFF2ECC71) to Color(0xFFC4F56B)
    StoreId.TARGET -> Color(0xFFFF2D3D) to Color(0xFFFF8A94)
    else -> customPairs[Math.floorMod(store.name.hashCode(), customPairs.size)]
}

private val customPairs = listOf(
    Color(0xFFFFB020) to Color(0xFFFFE066),
    Color(0xFF8B7CFF) to Color(0xFF38C8FF),
    Color(0xFF2EF2C8) to Color(0xFF38C8FF),
    Color(0xFFFF4F8B) to Color(0xFFB44CFF),
    Color(0xFFFF8A3D) to Color(0xFFFFD166),
    Color(0xFF7CFF6B) to Color(0xFF2EF2C8),
)

object Type {
    val hero = TextStyle(fontSize = 54.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.5).sp, lineHeight = 58.sp)
    val bigPrice = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, lineHeight = 42.sp)
    val price = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, lineHeight = 30.sp)
    val screenTitle = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp, lineHeight = 40.sp)
    val title = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, lineHeight = 24.sp)
    val body = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 21.sp)
    val small = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 18.sp)
    val label = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, lineHeight = 14.sp)
}

@Composable
fun MorpheusTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Palette.Gold,
        onPrimary = Color(0xFF231800),
        primaryContainer = Color(0xFF3A2E00),
        onPrimaryContainer = Palette.GoldHi,
        secondary = Palette.Teal,
        onSecondary = Color(0xFF00241C),
        tertiary = Palette.Violet,
        background = Palette.Void,
        onBackground = Palette.Text,
        surface = Palette.Panel,
        onSurface = Palette.Text,
        surfaceVariant = Color(0xFF1D2254),
        onSurfaceVariant = Palette.Sub,
        surfaceContainerLowest = Palette.Void,
        surfaceContainerLow = Palette.Deep,
        surfaceContainer = Palette.Panel,
        surfaceContainerHigh = Color(0xFF1A2050),
        surfaceContainerHighest = Color(0xFF22285C),
        error = Palette.Danger,
        outline = Color(0x66FFFFFF),
        outlineVariant = Color(0x26FFFFFF),
    )
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
