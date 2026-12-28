package net.alummahnow.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import net.alummahnow.design.theme.DarkHeaderBehindStatusBar
import net.alummahnow.design.theme.FanousTheme
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * The web header (`.aun-header` in packages/fanous-tokens/nav/aun-nav.css with the theme's `--m-header` and
 * `--m-header-edge`): the registry's `header` material behind the status bar and the bar, then the `navBorder`
 * line and the header edge (Fawanees: a 1dp gold rule at 66%). Content goes in a 64dp row.
 *
 * The web header is dark in both modes. With [followMode] the bar follows the page instead, as the viewer's Home
 * header does: in Light it is the light page surface with the page's text and icon colours, and keeps the theme's
 * gold header edge; in Dark it is the web header.
 */
@Composable
fun FanousHeaderBar(
    modifier: Modifier = Modifier,
    height: Dp = HeaderHeight,
    insets: WindowInsets = WindowInsets.statusBars,
    followMode: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val theme = LocalFanous.current
    val light = followMode && !theme.dark
    val page = MaterialTheme.colorScheme
    val ink = if (light) {
        FanousHeaderInk(text = page.onBackground, icon = page.onSurface, border = page.outlineVariant, hover = page.surfaceVariant)
    } else {
        null
    }
    if (!light && insets.getTop(LocalDensity.current) > 0) DarkHeaderBehindStatusBar()
    Column(modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalFanousHeaderInk provides ink) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (light) Modifier.background(page.background) else Modifier.fanousLayers(theme.material.header, RectangleShape))
                    .windowInsetsPadding(insets)
                    .heightIn(min = height)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
        FanousHeaderEdge(theme, line = !light)
    }
}

/** The colours of the header's text, icons, button rings and pressed fill; null is the web header's `nav*` parts. */
@Immutable
data class FanousHeaderInk(val text: Color, val icon: Color, val border: Color, val hover: Color)

/** Set by [FanousHeaderBar] when it follows a light page; the header's own controls read it. */
val LocalFanousHeaderInk = staticCompositionLocalOf<FanousHeaderInk?> { null }

@Composable
private fun headerInk(): FanousHeaderInk = LocalFanousHeaderInk.current ?: LocalFanous.current.parts.let {
    FanousHeaderInk(it.navText.color, it.navIcon.color, it.navSearchBorder.color, it.navHover.color)
}

/**
 * The bottom edge of the header on its own, for bars drawn by someone else (rail header slot, TV). [line] draws the
 * `navBorder` rule above the edge; a light bar has no dark rule, only the theme's edge.
 *
 * The edge is the web's `box-shadow: var(--m-header-edge)` under a full-width bar. Hard lines (no blur, e.g.
 * Fawanees' gold rule) take their height in the layout. A blurred shadow (Lantern, Zujaj, Nahas: a soft glow with a
 * negative spread) takes no space and draws over what follows, fading as CSS fades it: a Gaussian with
 * σ = blur / 2 around the shadow's edge, `y + spread` below the bar. It is never a solid band.
 */
@Composable
fun FanousHeaderEdge(theme: FanousTheme = LocalFanous.current, line: Boolean = true) {
    val edge = theme.material.headerEdge.filter { !it.inset }
    val solid = edge.filter { it.blur <= 0f }.maxOfOrNull { max(it.y + it.spread, 0f) } ?: 0f
    Column(Modifier.fillMaxWidth()) {
        if (line) Box(Modifier.fillMaxWidth().height(1.dp).background(theme.parts.navBorder.color))
        if (edge.isNotEmpty()) {
            Spacer(
                Modifier.fillMaxWidth().height(solid.dp).drawBehind {
                    // CSS paints the first shadow on top, so draw from the last.
                    for (s in edge.asReversed()) {
                        val reach = s.y + s.spread
                        if (s.blur <= 0f) {
                            if (reach > 0f) drawRect(s.color.color, size = Size(size.width, reach.dp.toPx()))
                        } else {
                            val extent = reach + s.blur
                            if (extent <= 0f) continue
                            val sigma = s.blur / 2f
                            val steps = 16
                            val stops = Array(steps + 1) { i ->
                                val t = extent * i / steps
                                val alpha = s.color.color.alpha * shadowCoverage((t - reach) / sigma)
                                (i.toFloat() / steps) to s.color.color.copy(alpha = alpha)
                            }
                            drawRect(
                                Brush.verticalGradient(*stops, startY = 0f, endY = extent.dp.toPx()),
                                size = Size(size.width, extent.dp.toPx())
                            )
                        }
                    }
                }
            )
        }
    }
}

/** How much of a blurred shadow covers a point [z] standard deviations past its edge: 1 − Φ(z). */
internal fun shadowCoverage(z: Float): Float = (0.5 * erfc(z / sqrt(2.0))).toFloat().coerceIn(0f, 1f)

/** Complementary error function (Numerical Recipes' erfcc; error below 1.2e-7). */
private fun erfc(x: Double): Double {
    val z = abs(x)
    val t = 1.0 / (1.0 + 0.5 * z)
    var poly = 0.0
    for (c in ERFC_COEFFICIENTS.asReversed()) poly = poly * t + c
    val r = t * exp(-z * z + poly)
    return if (x >= 0) r else 2.0 - r
}

private val ERFC_COEFFICIENTS = listOf(
    -1.26551223, 1.00002368, 0.37409196, 0.09678418, -0.18628806,
    0.27886807, -1.13520398, 1.48851587, -0.82215223, 0.17087277
)

/** A screen title on the header, in `navText`. One that does not fit in a line has two smaller ones. */
@Composable
fun FanousHeaderTitle(text: String, modifier: Modifier = Modifier, large: Boolean = false) {
    var tight by remember(text, large) { mutableStateOf(false) }
    Text(
        text,
        modifier.semantics { heading() },
        color = headerInk().text,
        fontSize = if (tight) {
            15.sp
        } else if (large) {
            22.sp
        } else {
            18.sp
        },
        lineHeight = if (tight) 20.sp else TextUnit.Unspecified,
        fontWeight = if (large) FontWeight.Bold else FontWeight.SemiBold,
        maxLines = if (tight) 2 else 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (it.hasVisualOverflow) tight = true }
    )
}

/**
 * A control on the header, as the web draws it (`.aun-icon-btn`, `.upload-action`): an outlined pill in
 * `navSearchBorder`, `navText` label, `navIcon` icon, `navHover` while pressed. With no label it is a round icon
 * button; `outlined = false` drops the ring, as the web's account button does.
 */
@Composable
fun FanousHeaderButton(
    onClick: () -> Unit,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    label: String? = null,
    outlined: Boolean = true,
    leading: (@Composable () -> Unit)? = null
) {
    val ink = headerInk()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(4.dp)
            .clip(CircleShape)
            .background(if (pressed) ink.hover else Color.Transparent)
            .then(if (outlined) Modifier.border(1.dp, ink.border, CircleShape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .padding(horizontal = if (label != null) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        leading?.invoke()
        if (icon != null) Icon(icon, contentDescription = null, tint = ink.icon, modifier = Modifier.size(20.dp))
        if (label != null) Text(label, color = ink.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Height of the header row, as the web header (4rem). */
val HeaderHeight = 64.dp
