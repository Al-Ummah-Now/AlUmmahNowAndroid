package net.alummahnow.feature.viewer.profile

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.viewer.AvatarImage
import net.alummahnow.core.bridge.viewer.ProfileImage
import net.alummahnow.design.R as DesignR
import net.alummahnow.design.components.FanousButton
import net.alummahnow.design.components.FanousButtonKind
import net.alummahnow.design.theme.FanousTokens
import net.alummahnow.feature.viewer.R

/**
 * The web's crop (`ImageCropDialog`) as plain geometry: at zoom 1 the picture just covers the frame; zoom goes to
 * [MAX_ZOOM]; panning never shows an empty edge. Offsets are the picture centre's distance from the frame centre.
 */
class CropGeometry(private val sourceWidth: Int, private val sourceHeight: Int, private val frame: Size) {
    private val base = max(frame.width / sourceWidth, frame.height / sourceHeight)

    fun scale(zoom: Float) = base * zoom

    fun clamp(offset: Offset, zoom: Float): Offset {
        val s = scale(zoom)
        val maxX = max(0f, (sourceWidth * s - frame.width) / 2)
        val maxY = max(0f, (sourceHeight * s - frame.height) / 2)
        return Offset(offset.x.coerceIn(-maxX, maxX), offset.y.coerceIn(-maxY, maxY))
    }

    /** The picture's pixels inside the frame. */
    fun sourceRect(offset: Offset, zoom: Float): Rect {
        val s = scale(zoom)
        val left = sourceWidth / 2f - (frame.width / 2 + offset.x) / s
        val top = sourceHeight / 2f - (frame.height / 2 + offset.y) / s
        return Rect(left, top, left + frame.width / s, top + frame.height / s)
    }

    companion object {
        const val MIN_ZOOM = 1f
        const val MAX_ZOOM = 4f
    }
}

/** Draws [rect] of [source] at the size the web uploads ([ProfileImage.outWidth] by [ProfileImage.outHeight]), as JPEG. */
fun cropToJpeg(source: Bitmap, rect: Rect, kind: ProfileImage): ByteArray {
    val out = Bitmap.createBitmap(kind.outWidth, kind.outHeight, Bitmap.Config.ARGB_8888)
    val src = android.graphics.Rect(rect.left.roundToInt(), rect.top.roundToInt(), rect.right.roundToInt(), rect.bottom.roundToInt())
    android.graphics.Canvas(out).drawBitmap(
        source,
        src,
        android.graphics.Rect(0, 0, kind.outWidth, kind.outHeight),
        Paint(Paint.FILTER_BITMAP_FLAG)
    )
    var quality = JPEG_QUALITY
    var bytes: ByteArray
    do {
        bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
        quality -= QUALITY_STEP
    } while (bytes.size > AvatarImage.MAX_BYTES && quality > MIN_QUALITY)
    out.recycle()
    return bytes
}

/** A picked picture, upright and at most [MAX_SIDE] pixels on its long side; null when it cannot be read. */
fun decodePicked(resolver: ContentResolver, uri: Uri): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = max(info.size.width, info.size.height)
            if (long > MAX_SIDE) {
                val f = MAX_SIDE.toFloat() / long
                decoder.setTargetSize((info.size.width * f).roundToInt(), (info.size.height * f).roundToInt())
            }
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }
}.getOrNull()

/** Crop the picked picture: drag to move, pinch or the slider to zoom; the avatar's frame is round, the cover's wide. */
@Composable
fun CropScreen(source: ImageBitmap, kind: ProfileImage, onDone: (ByteArray) -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    var zoom by remember { mutableFloatStateOf(CropGeometry.MIN_ZOOM) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var working by remember { mutableStateOf(false) }
    var shownFrame by remember { mutableStateOf(Size.Zero) }
    val scope = rememberCoroutineScope()
    val title = stringResource(if (kind == ProfileImage.AVATAR) R.string.viewer_crop_photo_title else R.string.viewer_crop_cover_title)
    Column(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.systemBars)
            .testTag("crop-screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.fillMaxWidth().padding(FanousTokens.Spacing.md).semantics { heading() }
        )
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val margin = with(density) { FanousTokens.Spacing.lg.toPx() }
            val viewport = with(density) { Size(maxWidth.toPx(), maxHeight.toPx()) }
            val frame = frameSize(viewport, kind.aspect, margin)
            shownFrame = frame
            val geometry = remember(source, frame) { CropGeometry(source.width, source.height, frame) }
            CropCanvas(
                source,
                kind,
                geometry,
                frame,
                zoom,
                offset,
                Modifier.fillMaxSize().pointerInput(geometry) {
                    detectTransformGestures { _, pan, change, _ ->
                        zoom = (zoom * change).coerceIn(CropGeometry.MIN_ZOOM, CropGeometry.MAX_ZOOM)
                        offset = geometry.clamp(offset + pan, zoom)
                    }
                }
            )
        }
        Column(Modifier.widthIn(max = MAX_CONTROLS.dp).padding(FanousTokens.Spacing.md)) {
            Text(
                stringResource(R.string.viewer_crop_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val zoomLabel = stringResource(R.string.viewer_crop_zoom)
            Slider(
                value = zoom,
                onValueChange = { zoom = it },
                valueRange = CropGeometry.MIN_ZOOM..CropGeometry.MAX_ZOOM,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = zoomLabel }.testTag("crop-zoom")
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FanousTokens.Spacing.sm, Alignment.End)) {
                FanousButton(
                    stringResource(DesignR.string.aun_cancel),
                    onCancel,
                    Modifier.testTag("crop-cancel"),
                    kind = FanousButtonKind.Ghost
                )
                FanousButton(
                    stringResource(R.string.viewer_crop_use),
                    onClick = {
                        working = true
                        val geometry = CropGeometry(source.width, source.height, shownFrame)
                        val rect = geometry.sourceRect(geometry.clamp(offset, zoom), zoom)
                        scope.launch {
                            val bytes = withContext(Dispatchers.Default) { cropToJpeg(source.asAndroidBitmap(), rect, kind) }
                            working = false
                            onDone(bytes)
                        }
                    },
                    modifier = Modifier.testTag("crop-use"),
                    kind = FanousButtonKind.Primary,
                    enabled = !working
                )
            }
        }
    }
}

@Composable
private fun CropCanvas(
    source: ImageBitmap,
    kind: ProfileImage,
    geometry: CropGeometry,
    frame: Size,
    zoom: Float,
    offset: Offset,
    modifier: Modifier
) {
    val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA)
    val edge = MaterialTheme.colorScheme.outline
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val clamped = geometry.clamp(offset, zoom)
            val s = geometry.scale(zoom)
            val w = source.width * s
            val h = source.height * s
            drawImage(
                source,
                dstOffset = IntOffset((center.x + clamped.x - w / 2).roundToInt(), (center.y + clamped.y - h / 2).roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt())
            )
            val hole = Rect(Offset(center.x - frame.width / 2, center.y - frame.height / 2), frame)
            val path = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                if (kind == ProfileImage.AVATAR) addOval(hole) else addRect(hole)
            }
            drawPath(path, scrim)
            val outline = Path().apply { if (kind == ProfileImage.AVATAR) addOval(hole) else addRect(hole) }
            drawPath(outline, edge, style = Stroke(width = 2.dp.toPx()))
        }
    }
}

/** The largest frame of [aspect] that fits [viewport] inside [margin]. */
internal fun frameSize(viewport: Size, aspect: Float, margin: Float): Size {
    val w = (viewport.width - 2 * margin).coerceAtLeast(1f)
    val h = (viewport.height - 2 * margin).coerceAtLeast(1f)
    return if (w / h > aspect) Size(h * aspect, h) else Size(w, w / aspect)
}

private const val JPEG_QUALITY = 90
private const val QUALITY_STEP = 10
private const val MIN_QUALITY = 50
private const val MAX_SIDE = 4096
private const val SCRIM_ALPHA = 0.6f
private const val MAX_CONTROLS = 560
