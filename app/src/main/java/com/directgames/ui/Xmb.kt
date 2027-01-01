package com.directgames.ui

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Typography
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.directgames.R

/** The colours of one look. */
internal class Palette(
    val night: Color, val accent: Color, val second: Color,
    /** Where the main button's colour ends. */
    val bright: Color,
    val onAccent: Color, val surface: Color, val faint: Color,
    /** A sheet, a menu that drops down, a card with no picture, and a chip that is not chosen. */
    val panel: Color, val menu: Color, val tile: Color, val chip: Color,
)

private val OWN = Palette(
    night = Color(0xFF0B0F1A), accent = Color(0xFF22D3EE), second = Color(0xFF6366F1), bright = Color(0xFF38BDF8), onAccent = Color(0xFF00252C),
    surface = Color(0xFF131A2A), faint = Color(0xFFB6C2D9), panel = Color(0xFF121828), menu = Color(0xFA242937), tile = Color(0xFF151C2E), chip = Color(0xA8101A2C),
)

/** Bannerlator's "Charcoal": plain greys and one soft blue. */
internal val CHARCOAL = Palette(
    night = Color(0xFF161616), accent = Color(0xFF8AB4FF), second = Color(0xFF8AB4FF), bright = Color(0xFF8AB4FF), onAccent = Color(0xFF06142E),
    surface = Color(0xFF1F1F1F), faint = Color(0xFFC0C0C0), panel = Color(0xFF262626), menu = Color(0xFA2E2E2E), tile = Color(0xFF2A2A2A), chip = Color(0xD92A2A2A),
)

/** Which look is drawn. */
internal object Xmb {
    /** True only while a page of the app itself is in front: what lies over a running game stays DirectGames'. */
    var on by mutableStateOf(false)
    val palette get() = if (on) CHARCOAL else OWN
}

/**
 * The XMB look is measured by screenshots of Bannerlator on a OnePlus 15, 2000 x 917: [dp] and [sp] give what so many of
 * their pixels are on this screen, whatever its size.
 */
internal class Measure(private val px: Float, private val density: Density) {
    fun dp(n: Number): Dp = with(density) { (n.toFloat() * px).toDp() }
    fun sp(n: Number): TextUnit = with(density) { (n.toFloat() * px).toSp() }
}

@Composable
internal fun measure(): Measure {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    return remember(size, density) { Measure(minOf(size.width, size.height) / 917f, density) }
}

/** A panel of the XMB's glass: a thin light veil, brighter at the top, with a thin edge. */
internal fun Modifier.frost(shape: Shape, strength: Float = 1f) = this
    .clip(shape)
    .background(Color.White.copy(alpha = 0.085f * strength))
    .background(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f * strength), 0.6f to Color.Transparent))
    .border(1.dp, Color.White.copy(alpha = 0.13f), shape)

/** The XMB's page: charcoal, a shade lighter towards the top left corner. */
internal fun Modifier.sweep() = drawWithCache {
    val brush = Brush.linearGradient(0f to Color(0xFF1F1F1F), 0.55f to CHARCOAL.night, 1f to CHARCOAL.night, start = Offset.Zero, end = Offset(size.width, size.height))
    onDrawBehind { drawRect(brush) }
}

/** The XMB's mark of what the controller is on. */
internal fun Modifier.marked(shape: Shape) = this
    .border(2.dp, CHARCOAL.accent, shape)
    .drawWithContent { drawContent(); drawRect(CHARCOAL.accent.copy(alpha = 0.10f)) }

private val Nunito = FontFamily(
    Font(R.font.nunito_sans_regular, FontWeight.Normal), Font(R.font.nunito_sans_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_sans_bold, FontWeight.Bold), Font(R.font.nunito_sans_extrabold, FontWeight.ExtraBold),
)
private val Sora = FontFamily(Font(R.font.sora_semibold, FontWeight.SemiBold), Font(R.font.sora_bold, FontWeight.Bold), Font(R.font.sora_extrabold, FontWeight.ExtraBold))

/** Bannerlator's letters: Sora for headings, Nunito Sans for the rest. */
internal val XmbType: Typography by lazy {
    val t = Typography()
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = Sora, fontWeight = FontWeight.ExtraBold),
        displayMedium = t.displayMedium.copy(fontFamily = Sora, fontWeight = FontWeight.ExtraBold),
        displaySmall = t.displaySmall.copy(fontFamily = Sora, fontWeight = FontWeight.ExtraBold),
        headlineLarge = t.headlineLarge.copy(fontFamily = Sora, fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontFamily = Sora, fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontFamily = Sora, fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontFamily = Sora, fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontFamily = Sora, fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontFamily = Sora, fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.SemiBold),
        bodyMedium = t.bodyMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.Normal),
        bodySmall = t.bodySmall.copy(fontFamily = Nunito, fontWeight = FontWeight.Normal),
        labelLarge = t.labelLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
        labelMedium = t.labelMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
        labelSmall = t.labelSmall.copy(fontFamily = Nunito, fontWeight = FontWeight.Bold),
    )
}
