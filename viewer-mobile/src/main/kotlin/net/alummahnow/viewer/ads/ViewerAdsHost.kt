package net.alummahnow.viewer.ads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import net.alummahnow.core.bridge.ads.AdViewer
import net.alummahnow.core.bridge.ads.AdsHost
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.studio.StudioAccount

/**
 * The viewer app for our own ads. [isReadable]: the accounts on this device could be read; until then nobody is taken for
 * a guest.
 */
internal class ViewerAdsHost(
    context: Context,
    private val catalog: CatalogRepository,
    private val active: () -> StudioAccount?,
    private val accounts: () -> List<StudioAccount>,
    private val isReadable: () -> Boolean,
    private val token: suspend () -> String?
) : AdsHost {
    private val network = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override val viewer: AdViewer
        get() {
            val account = active()
            return when {
                !isReadable() -> AdViewer.Unknown
                account != null -> if (account.needsReauth) AdViewer.Unknown else AdViewer.Account(account.userId)
                accounts().isEmpty() -> AdViewer.Guest
                else -> AdViewer.Unknown
            }
        }

    override suspend fun accessToken(): String? = token()

    override suspend fun adsFeature(token: String?): Boolean? = catalog.viewerFeatures(token)?.ads

    override val isOnline: Boolean
        get() = network?.activeNetwork?.let(network::getNetworkCapabilities)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
