package net.alummahnow.viewer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.ads.AdViewer
import net.alummahnow.core.bridge.catalog.CatalogRepository
import net.alummahnow.core.bridge.studio.StudioAccount
import net.alummahnow.core.bridge.studio.UserFeatures
import net.alummahnow.viewer.ads.ViewerAdsHost
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Who the app says is there. Whoever is not known for sure is neither a guest nor an account, and gets no ads. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ViewerAdsHostTest {
    private val salma = FakeAccountSession.SALMA.copy(needsReauth = false)
    private val asked = mutableListOf<String?>()
    private var features: UserFeatures? = null

    private fun host(
        active: StudioAccount?,
        accounts: List<StudioAccount> = listOfNotNull(
            active
        ),
        isReadable: Boolean = true
    ): ViewerAdsHost {
        val catalog = object : CatalogRepository by BrandCatalog() {
            override suspend fun viewerFeatures(token: String?): UserFeatures? {
                asked += token
                return features
            }
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        return ViewerAdsHost(context, catalog, { active }, { accounts }, { isReadable }, { "t" })
    }

    @Test fun nobodySignedInIsAGuest() = assertEquals(AdViewer.Guest, host(null).viewer)

    @Test fun theAccountInUse() = assertEquals(AdViewer.Account(salma.userId), host(salma).viewer)

    @Test fun aSignInThatRanOutIsNotAGuest() = assertEquals(AdViewer.Unknown, host(salma.copy(needsReauth = true)).viewer)

    @Test fun accountsThatCouldNotBeReadAreNotAGuest() = assertEquals(AdViewer.Unknown, host(null, isReadable = false).viewer)

    @Test fun accountsWithNoneInUseAreNotAGuest() = assertEquals(AdViewer.Unknown, host(null, listOf(salma)).viewer)

    @Test fun theAnswerIsReadForTheTokenGiven() = runTest {
        assertEquals(null, host(salma).adsFeature("t-1"))
        features = UserFeatures(setOf(UserFeatures.ADS))
        assertEquals(true, host(salma).adsFeature("t-1"))
        features = UserFeatures.NONE
        assertEquals(false, host(null).adsFeature(null))
        assertEquals(listOf("t-1", "t-1", null), asked)
    }
}
