package net.alummahnow.design.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import net.alummahnow.design.R

/** The brand's name in the app's language: alone, and after "for" (Arabic joins «لـ» to it: «للأمة الآن»). */
data class BrandText(val name: String, val nameFor: String)

/** The open brand, in an app that serves several (Admin). Null is the build's own brand. */
val LocalBrandText = staticCompositionLocalOf<BrandText?> { null }

@Composable
fun brandText(): BrandText =
    LocalBrandText.current ?: BrandText(stringResource(R.string.aun_brand), stringResource(R.string.aun_brand_for))
