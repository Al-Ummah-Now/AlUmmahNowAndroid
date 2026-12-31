package net.alummahnow.viewer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import net.alummahnow.core.bridge.links.StudioHandOff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSigningInfo

@OptIn(ExperimentalStdlibApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class InstalledStudioAppTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val key = Signature("a1b2")
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).toHexString()
    private var named = emptySet<String>()
    private val studio = InstalledStudioApp(context, STUDIO, { named }, isPublished = false)
    private val page = StudioHandOff("https://videos.example.test/en/studio/ch-1", "user-1", upload = true)

    private fun install(name: String, signature: Signature) {
        val info = PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                enabled = true
            }
            @Suppress("DEPRECATION")
            signatures = arrayOf(signature)
            signingInfo = Shadow.newInstanceOf(SigningInfo::class.java)
        }
        Shadow.extract<ShadowSigningInfo>(info.signingInfo!!).setSignatures(arrayOf(signature))
        shadowOf(context.packageManager).installPackage(info)
    }

    private fun started() = shadowOf(context as android.app.Application).nextStartedActivity

    @Test
    fun notInstalledTheWebsiteOpens() = runTest {
        assertFalse(studio.isInstalled)
        assertFalse(studio.open(page))
        assertNull(started())
    }

    @Test
    fun anAppWithItsNameFromSomeoneElseIsNotOpened() = runTest {
        install(STUDIO, key)
        named = setOf("00".repeat(32))
        assertTrue(studio.isInstalled)
        assertFalse(studio.open(page))
        assertNull(started())
    }

    @Test
    fun signedWithTheCertificateTheSiteNamesItOpensThere() = runTest {
        install(STUDIO, key)
        named = setOf(sha256)
        assertTrue(studio.open(page))
        val intent = started()
        assertEquals(STUDIO, intent.`package`)
        assertEquals(page.url, intent.dataString)
        assertEquals("user-1", intent.getStringExtra(StudioHandOff.EXTRA_ACCOUNT))
        assertTrue(intent.getBooleanExtra(StudioHandOff.EXTRA_UPLOAD, false))
        assertEquals("nothing else goes along", 2, intent.extras!!.size())
    }

    @Test
    fun theStorePageIsOfferedOnlyOncePublished() {
        assertNull(studio.storeUrl)
        val published = InstalledStudioApp(context, STUDIO, { named }, isPublished = true)
        assertEquals("https://play.google.com/store/apps/details?id=$STUDIO", published.storeUrl)
    }

    @Test
    fun thisBuildOpensTheStudioOfItsOwnEnvironment() {
        assertEquals("net.alummahnow.studio.qa", BuildConfig.STUDIO_APP_ID)
        assertFalse(BuildConfig.STUDIO_PUBLISHED)
    }

    private companion object {
        const val STUDIO = "net.example.studio"
    }
}
