package net.alummahnow.design.theme

import android.content.Context
import android.content.SharedPreferences
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.alummahnow.fanous.FanousThemeId

/** Where the last site theme the endpoint named is kept, so the next launch starts on it, online or not. */
interface SiteThemeCache {
    fun read(): String?
    fun write(id: String)
}

/** [SiteThemeCache] in the app's own preferences. */
class PrefsSiteThemeCache(private val prefs: SharedPreferences) : SiteThemeCache {
    constructor(context: Context, name: String = PREFS) : this(context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE))

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(id: String) {
        prefs.edit().putString(KEY, id).apply()
    }

    companion object {
        const val PREFS = "aun_site_theme"
        private const val KEY = "site_theme"
    }
}

/**
 * The site theme an admin set (`site.theme`), the one every website renders, for the app's windows.
 *
 * Order of truth, as on Apple (`SiteThemeStore.swift`) and the web (`apps/web/src/lib/theme/site-theme.ts`):
 * a pinned id (screenshots and tests), then the last value the endpoint answered (kept across launches), then
 * Fawanees, the site default ([FanousThemeId.FALLBACK], `DEFAULT_SITE_THEME`). An id the registry does not have (a
 * theme package made in the admin, whose CSS only a browser can render) is Fawanees. A failed read keeps what shows.
 *
 * @param read the endpoint (`HttpSiteThemeService::siteTheme`); null reads nothing (tests, fixtures).
 * @param brandTheme the brand's own default, for a brand whose site default is not Fawanees.
 * @param minIntervalMs reads at most this often, like the web's 30-second setting cache.
 * @param onReadFailed told of a read that failed (the app logs it); the theme showing stays.
 */
class SiteThemeStore(
    private val read: (suspend () -> String)?,
    private val cache: SiteThemeCache,
    private val pinned: String? = null,
    private val brandTheme: FanousThemeId = FanousThemeId.FALLBACK,
    private val minIntervalMs: Long = MIN_INTERVAL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val onReadFailed: (Exception) -> Unit = {}
) {
    private val current = MutableStateFlow(known(pinned ?: runCatching { cache.read() }.getOrNull()))

    /** The theme the windows draw. */
    val id: StateFlow<FanousThemeId> = current.asStateFlow()

    private var lastReadAt: Long? = null

    /** Reads the endpoint; on an answer shows and keeps it. Errors leave the current theme in place. */
    suspend fun refresh(force: Boolean = false) {
        val read = read ?: return
        if (pinned != null) return
        val now = nowMs()
        val last = lastReadAt
        if (!force && last != null && now - last in 0 until minIntervalMs) return
        val answer = try {
            read()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            // Offline, a 503 or an answer we cannot read: the theme showing (the kept one, else Fawanees) stays
            onReadFailed(e)
            return
        }
        lastReadAt = now
        val resolved = known(answer)
        runCatching { cache.write(resolved.wire) }
        current.value = resolved
    }

    private fun known(id: String?): FanousThemeId = FanousThemeId.entries.firstOrNull { it.wire == id } ?: brandTheme

    companion object {
        /** The web reads the setting at most every 30 s (`TTL_SECONDS`); a foreground return reads no more often. */
        const val MIN_INTERVAL_MS = 30_000L
    }
}
