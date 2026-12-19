package net.alummahnow.feature.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.theme.FanousTokens

/**
 * The Home top bar: the logo, the app name, then [actions] (icon buttons and the account control).
 *
 * The name is always one whole line: never wrapped or ellipsized. English uses the smaller title style
 * (`home_brand_small`); Arabic keeps the headline. When the name fits at full size beside the actions, the bar keeps
 * its 12dp gaps. When it does not (a 360dp phone with every action), the actions close up to their 48dp touch
 * targets, and if the name still has too little room its text scales down until it fits.
 */
@Composable
internal fun HomeBrandRow(modifier: Modifier = Modifier, actions: @Composable () -> Unit) {
    val brand = stringResource(R.string.home_brand)
    val style = if (booleanResource(R.bool.home_brand_small)) {
        MaterialTheme.typography.titleMedium
    } else {
        MaterialTheme.typography.headlineSmall
    }
    val measurer = rememberTextMeasurer()
    val fullWidth = remember(brand, style, measurer) { measurer.measure(brand, style, maxLines = 1, softWrap = false).size.width }
    Layout(
        content = {
            Image(painterResource(DesignR.drawable.aun_logo), contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
            Text(
                brand,
                style = style,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = MinBrandSize, maxFontSize = style.fontSize, stepSize = 0.5.sp),
                modifier = Modifier.semantics { heading() }
            )
            actions()
        },
        modifier = modifier
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val logo = measurables[0].measure(loose)
        val tail = measurables.drop(2).map { it.measure(loose) }
        val tailWidth = tail.sumOf { it.width }
        val gap = FanousTokens.Spacing.md.roundToPx()
        fun room(lead: Int, trail: Int, between: Int): Int =
            constraints.maxWidth - logo.width - lead - tailWidth - if (tail.isEmpty()) 0 else trail + between * (tail.size - 1)
        val roomy = room(gap, gap, gap) >= fullWidth
        val lead = if (roomy) gap else FanousTokens.Spacing.sm.roundToPx()
        val trail = if (roomy) gap else FanousTokens.Spacing.xs.roundToPx()
        val between = if (roomy) gap else 0
        val titleWidth = room(lead, trail, between).coerceAtLeast(0)
        val title = measurables[1].measure(Constraints(minWidth = titleWidth, maxWidth = titleWidth))
        val height = maxOf(logo.height, title.height, tail.maxOfOrNull { it.height } ?: 0).coerceAtLeast(constraints.minHeight)
        layout(constraints.maxWidth, height) {
            var x = 0
            logo.placeRelative(x, (height - logo.height) / 2)
            x += logo.width + lead
            title.placeRelative(x, (height - title.height) / 2)
            x += title.width + trail
            tail.forEach {
                it.placeRelative(x, (height - it.height) / 2)
                x += it.width + between
            }
        }
    }
}

/** The smallest the app name scales to before the bar runs out of room. */
private val MinBrandSize = 10.sp
