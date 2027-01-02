package net.alummahnow.admin.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.CachePolicy
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.admin.PrivateHttp
import net.alummahnow.picture.PictureRenderers

/** The signed-in person's token now; null when nobody is signed in. */
typealias StaffToken = suspend () -> String?

/**
 * Owner rule, absolute: "never cache or download on phone or native app ever, only encrypted stream."
 *
 * - The player streams over [PrivateHttp] (TLS, no-store) with no `SimpleCache`, no `CacheDataSource` and no
 *   downloads. Media3 buffers in memory only.
 * - The image loader has no disk cache and no network cache; review frames are decoded from bytes in memory.
 * - Nothing here writes to `MediaStore`, offers share or save, or keeps a signed URL past the open item.
 * `MediaNeverOnDiskTest` (unit) and `MediaNeverOnDiskDeviceTest` (instrumented) fail if any media reaches disk.
 */
@OptIn(UnstableApi::class)
object PrivateMedia {
    /** The only data source the player uses. */
    fun dataSourceFactory(token: StaffToken? = null): DataSource.Factory {
        val source = OkHttpDataSource.Factory(PrivateHttp.client)
        if (token == null) return source
        // Asked for at each request: a long track outlives a token. The player loads on its own thread.
        return ResolvingDataSource.Factory(source) { spec ->
            val bearer = try {
                runBlocking { token() }
            } catch (e: CoreError) {
                throw IOException(e)
            } ?: throw IOException("signed out")
            spec.withAdditionalHeaders(mapOf("Authorization" to "Bearer $bearer"))
        }
    }

    /** With a [token] the player is only for the server's own addresses, never for another host's. */
    fun newPlayer(context: Context, token: StaffToken? = null): ExoPlayer = ExoPlayer.Builder(context, PictureRenderers(context))
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory(token)))
        .build()

    /** Coil, for any image the shared design components load: memory only, over the private client. */
    fun imageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .diskCache(null)
        .diskCachePolicy(CachePolicy.DISABLED)
        .networkCachePolicy(CachePolicy.DISABLED)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { PrivateHttp.client })) }
        .build()

    /** A picture's bytes, in memory only; null when it cannot be loaded. Never with the person's token: pictures are on another host. */
    suspend fun load(address: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            PrivateHttp.client.newCall(PrivateHttp.request(address).build()).execute().use {
                if (it.isSuccessful) it.body.bytes() else null
            }
        } catch (e: IOException) {
            AunLog.w("admin", "picture not loaded", "type" to e.javaClass.simpleName)
            null
        } catch (e: IllegalArgumentException) {
            AunLog.w("admin", "picture address refused", "type" to e.javaClass.simpleName)
            null
        }
    }

    /** Decodes a frame in memory. Blurred frames keep only a tiny copy, so the sharp pixels are dropped at once. */
    fun decode(bytes: ByteArray, blurred: Boolean): Bitmap? {
        val full = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        if (!blurred) return full
        val w = BLUR_WIDTH
        val h = (full.height * w / full.width.coerceAtLeast(1)).coerceAtLeast(1)
        return Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    }

    private const val BLUR_WIDTH = 6
}
