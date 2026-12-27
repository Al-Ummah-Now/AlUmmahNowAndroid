package net.alummahnow.player.captions

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog

/**
 * The font that adds vowel marks (Tashkeel Captions, SIL OFL 1.1, assets/fonts/OFL-TashkeelCaptions.txt). It is packed in
 * the app, so it works without a connection, and is unpacked and read only once the viewer chooses it.
 */
object VowelMarkFont {
    private const val ASSET = "fonts/TashkeelCaptions.ttf"
    private val lock = Mutex()

    @Volatile private var loaded: Typeface? = null

    /** Null when the device cannot read it (no room to unpack it): captions keep the usual font. */
    suspend fun load(context: Context): Typeface? = loaded ?: lock.withLock {
        loaded ?: withContext(Dispatchers.IO) { read(context.applicationContext) }.also { loaded = it }
    }

    /**
     * From a file rather than the packed asset: Android maps a file and keeps in memory only the parts it reads, while an
     * asset would stay there whole (10 MB), which matters on a TV.
     */
    private fun read(context: Context): Typeface? = try {
        val size = context.assets.open(ASSET).use { it.available() }
        val file = File(context.cacheDir, "tashkeel-captions-$size.ttf")
        if (file.length() != size.toLong()) {
            val part = File.createTempFile("tashkeel", ".part", context.cacheDir)
            context.assets.open(ASSET).use { from -> part.outputStream().use(from::copyTo) }
            if (!part.renameTo(file)) throw IOException("could not keep the unpacked font")
        }
        // Drawing a first word reads the font's rules, which takes much longer than any line after it
        Typeface.Builder(file).build()?.also { font -> Paint().apply { typeface = font }.measureText("السلام") }
    } catch (e: IOException) {
        AunLog.w("player", "vowel marks font unavailable", "error" to e.javaClass.simpleName)
        null
    }
}

/**
 * Android shapes text one word at a time and cuts it at the ordinary space, but some marks depend on the words around:
 * «إن شاء» would become «إنّ شاء». The font has the same space under this code too, where Android does not cut and still
 * breaks a line. For drawing only: the text someone hears read or finds keeps its own spaces.
 */
const val JOINING_SPACE = '\u205F'

/** The font once [chosen] and read; null until then. */
@Composable
internal fun rememberVowelMarkFont(chosen: Boolean): Typeface? {
    val context = LocalContext.current
    val font by produceState<Typeface?>(null, chosen, context) { value = if (chosen) VowelMarkFont.load(context) else null }
    return font
}

/** `TypefaceSpan(Typeface)` is newer than the oldest Android the apps run on. */
internal class FontSpan(private val font: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(paint: TextPaint) {
        paint.typeface = font
    }

    override fun updateMeasureState(paint: TextPaint) {
        paint.typeface = font
    }
}
