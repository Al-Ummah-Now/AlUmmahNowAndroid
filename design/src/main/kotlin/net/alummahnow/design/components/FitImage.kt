package net.alummahnow.design.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * Whether a [picture] is shown whole in its [box], the website's `thumbnailFit`: one of about the box's shape fills it
 * (a sliver is cut), a clearly narrower one (a tall, square or 4:3 picture in a wide card) or a much wider one (a wide
 * picture in a tall card) would lose a face, so it is not cropped.
 */
fun showsWhole(picture: Size, box: Size): Boolean {
    if (listOf(picture, box).any { !it.isSpecified || it.minDimension <= 0f }) return false
    val ratio = (picture.width / picture.height) / (box.width / box.height)
    return ratio < 1 / NARROWER_TOLERANCE || ratio > WIDER_TOLERANCE
}

/** Fills the box as [ContentScale.Crop] does, unless the picture is of another shape ([showsWhole]): then all of it shows. */
object NeverCutHeads : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val scale = if (showsWhole(srcSize, dstSize)) ContentScale.Fit else ContentScale.Crop
        return scale.computeScaleFactor(srcSize, dstSize)
    }
}

/**
 * A video's picture in a box of any shape, never distorted and never cut down to a strip: see [showsWhole]. The room a
 * picture of another shape leaves is a blurred, darkened copy of itself, or with [hasBackdrop] off what is behind it.
 */
@Composable
fun FitImage(url: String, modifier: Modifier = Modifier, hasBackdrop: Boolean = true) {
    var picture by remember(url) { mutableStateOf(Size.Unspecified) }
    var box by remember { mutableStateOf(Size.Unspecified) }
    Box(modifier.clipToBounds().onSizeChanged { box = it.toSize() }) {
        if (hasBackdrop && showsWhole(picture, box)) {
            val context = LocalContext.current
            // Read very small: smooth already where the system has no blur (before Android 12), and next to no memory
            val small = remember(context, url) { ImageRequest.Builder(context).data(url).size(BACKDROP_PX).build() }
            AsyncImage(
                model = small,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = DARKEN,
                // Larger than the box, so the blur's soft rim falls outside it
                modifier = Modifier.matchParentSize().scale(BACKDROP_SCALE).blur(BACKDROP_BLUR).testTag(BACKDROP_TAG)
            )
        }
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = NeverCutHeads,
            onSuccess = { picture = it.painter.intrinsicSize },
            modifier = Modifier.matchParentSize()
        )
    }
}

/** Test tag of the blurred copy behind a picture that is shown whole. */
const val BACKDROP_TAG = "thumbnail-backdrop"

private const val NARROWER_TOLERANCE = 1.15f
private const val WIDER_TOLERANCE = 1.4f
private const val BACKDROP_PX = 48
private const val BACKDROP_SCALE = 1.5f
private val BACKDROP_BLUR = 16.dp
private val DARKEN = ColorFilter.tint(Color.Black.copy(alpha = 0.5f), BlendMode.SrcAtop)
