package net.alummahnow.viewer

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import java.time.Instant
import net.alummahnow.design.format.LocalNowMs
import net.alummahnow.design.format.currentLocale

/**
 * Local title-card art for the store screenshots: a thumbnail URL "fixture:thumbs/<name>.jpg" loads a test resource (no
 * network). Each card exists per language (scripts/title-cards.py --store): <name>.jpg has the Arabic title and
 * <name>.en.jpg the English one, so a frame only shows art in its own language.
 */
internal const val FIXTURE_THUMBS = "fixture:thumbs/"

/** Today in every frame, so "3 days ago" never drifts. */
internal val FIXTURE_NOW: Instant = Instant.parse("2026-12-18T12:00:00Z")

/** The resource for [data] in [language]: the English card unless the frame is Arabic. */
private fun fixtureResource(data: Any?, language: String): String? {
    // Local square fixtures: the US Navy Grace Hopper portrait from Matplotlib, and two channel logos drawn for the tests.
    if (data == "https://fixture.invalid/profile.png") return "profile.png"
    if (data == "https://fixture.invalid/channel.png") return "channel.png"
    if (data == "https://fixture.invalid/channel2.png") return "channel2.png"
    val path = (data as? String)?.removePrefix("https://fixture.invalid/")?.removePrefix("fixture:") ?: return null
    return if (language == "ar" || !path.endsWith(".jpg")) path else path.removeSuffix(".jpg") + ".en.jpg"
}

@OptIn(ExperimentalCoilApi::class)
private fun fixtureImages(language: String) = AsyncImagePreviewHandler { request ->
    val bitmap = fixtureResource(request.data, language)
        ?.let { FixtureImagesLoader::class.java.getResourceAsStream("/$it") }
        ?.use { BitmapFactory.decodeStream(it) }
    requireNotNull(bitmap) { "No $language fixture image for ${request.data}: run scripts/title-cards.py --store" }.asImage()
}

private object FixtureImagesLoader

/**
 * Renders [content] with fixture thumbnails drawn at once (Coil's preview path), as the screenshot tests need. The
 * card's language is the composition's locale (the Robolectric qualifiers the test sets).
 */
@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun WithFixtureImages(content: @Composable () -> Unit) {
    val language = currentLocale().language
    val handler = remember(language) { fixtureImages(language) }
    CompositionLocalProvider(
        LocalInspectionMode provides true,
        LocalAsyncImagePreviewHandler provides handler,
        LocalNowMs provides { FIXTURE_NOW.toEpochMilli() },
        content = content
    )
}
