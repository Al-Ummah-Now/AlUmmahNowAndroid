package net.alummahnow.feature.studio.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.widgets.WidgetPictures

/**
 * The channels' logos and the public videos' pictures, small, on the device: a widget is drawn at once and offline. They
 * are in the numbers' own folder, so what clears the numbers clears them too.
 */
class WidgetArt(
    private val folder: File,
    private val fetch: suspend (url: String) -> Bitmap?
) : WidgetPictures {
    constructor(folder: File, context: Context) : this(folder, { load(context, it) })

    private val memory = LruCache<String, Bitmap>(IN_MEMORY)

    override fun of(url: String?): Bitmap? {
        if (url.isNullOrEmpty()) return null
        return memory.get(url) ?: file(url).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.also { memory.put(url, it) }
    }

    /** Fetches what is missing of [urls] and drops everything else. True when there is something new to show. */
    suspend fun keep(urls: Set<String>, isStill: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val wanted = urls.associateBy { file(it).name }
        folder.listFiles()?.filter { it.name !in wanted }?.forEach { it.delete() }
        val missing = urls.filterNot { file(it).exists() }
        missing.count { url ->
            val picture = fetch(url)
            // The account may have changed while the picture was on its way.
            picture != null && isStill() && save(url, picture).also { if (!isStill()) clear() }
        } > 0
    }

    fun clear() {
        memory.evictAll()
        folder.deleteRecursively()
    }

    private fun save(url: String, picture: Bitmap): Boolean = try {
        folder.mkdirs()
        file(url).outputStream().use { picture.compress(FORMAT, QUALITY, it) }
        memory.put(url, picture)
        true
    } catch (e: IOException) {
        AunLog.w("widgets", "picture not saved", "type" to e.javaClass.simpleName)
        false
    }

    private fun file(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return File(folder, BigInteger(1, hash).toString(Character.MAX_RADIX))
    }

    private companion object {
        const val IN_MEMORY = 24
        const val QUALITY = 88
        const val WIDE = 400
        const val HIGH = 225

        val FORMAT: Bitmap.CompressFormat =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.PNG

        suspend fun load(context: Context, url: String): Bitmap? {
            val request = ImageRequest.Builder(context).data(url).size(WIDE, HIGH).precision(Precision.INEXACT)
                .memoryCachePolicy(CachePolicy.DISABLED).allowHardware(false).build()
            val picture = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
            // Hardware or odd configurations cannot be drawn into the widget's own bitmaps.
            return if (picture.config == Bitmap.Config.ARGB_8888) picture else picture.copy(Bitmap.Config.ARGB_8888, false)
        }
    }
}
