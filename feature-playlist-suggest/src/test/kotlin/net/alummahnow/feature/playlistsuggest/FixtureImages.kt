package net.alummahnow.feature.playlistsuggest

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalInspectionMode
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import net.alummahnow.design.format.currentLocale

private fun fixtureResource(data: Any?, language: String): String? {
    val path = (data as? String)?.removePrefix("fixture:") ?: return null
    return if (language == "ar") path else path.removeSuffix(".jpg") + ".en.jpg"
}

@OptIn(ExperimentalCoilApi::class)
private fun fixtureImages(language: String) = AsyncImagePreviewHandler { request ->
    val bitmap = fixtureResource(request.data, language)
        ?.let { FixtureImagesLoader::class.java.getResourceAsStream("/$it") }
        ?.use { BitmapFactory.decodeStream(it) }
    requireNotNull(bitmap) { "No $language fixture image for ${request.data}" }.asImage()
}

private object FixtureImagesLoader

@OptIn(ExperimentalCoilApi::class)
@Composable
internal fun WithFixtureImages(content: @Composable () -> Unit) {
    val language = currentLocale().language
    val handler = remember(language) { fixtureImages(language) }
    CompositionLocalProvider(LocalInspectionMode provides true, LocalAsyncImagePreviewHandler provides handler, content = content)
}
