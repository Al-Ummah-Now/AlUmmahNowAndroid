package net.alummahnow.viewer

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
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
    private val known = context.getSharedPreferences("certificates", Context.MODE_PRIVATE)

    /** What the site answers: null when it cannot be read. */
    private var named: Set<String>? = emptySet()
    private var reads = 0
    private val studio = studio()
    private val page = StudioHandOff("https://videos.example.test/en/studio/ch-1", "user-1", upload = true)

    /** One for each start of the app: what is kept lasts. */
    private fun studio(isPublished: Boolean = false) = InstalledStudioApp(
        context,
        STUDIO,
        {
            reads++
            named
        },
        known,
        isPublished
    )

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
        assertTrue("not looked yet: it is not offered", studio.isInstalled)
        studio.prepare()
        assertFalse(studio.isInstalled)
        assertFalse(studio.open(page))
        assertNull(started())
    }

    @Test
    fun anAppWithItsNameFromSomeoneElseIsNotOpened() = runTest {
        install(STUDIO, key)
        named = setOf("00".repeat(32))
        studio.prepare()
        assertTrue(studio.isInstalled)
        assertFalse(studio.open(page))
        assertNull(started())
    }

    /** As with our builds outside Play, which share one key: the site is not needed. */
    @Test
    fun signedAsThisAppItOpensWithoutTheSite() = runTest {
        install(context.packageName, key)
        install(STUDIO, key)
        named = null
        studio.prepare()
        assertTrue(studio.open(page))
        assertEquals(STUDIO, started().`package`)
        assertEquals(0, reads)
    }

    @Test
    fun theSiteIsReadOnceAndNotAtATap() = runTest {
        install(STUDIO, key)
        named = setOf(sha256)
        repeat(3) { studio.prepare() }
        repeat(3) { assertTrue(studio.open(page)) }
        assertEquals(1, reads)
    }

    /** The next start has no internet, or not yet: what was read before counts. */
    @Test
    fun whatWasReadLastsAndAReadingThatFailsChangesNothing() = runTest {
        install(STUDIO, key)
        named = setOf(sha256)
        studio.prepare()
        named = null
        val later = studio()
        assertTrue(later.open(page))
        later.prepare()
        assertTrue(later.open(page))
        named = setOf("00".repeat(32))
        later.prepare()
        assertFalse("the site names another one now", later.open(page))
    }

    @Test
    fun beforeTheSiteIsReadTheWebsiteOpensAtOnce() {
        install(STUDIO, key)
        named = setOf(sha256)
        assertFalse(studio.open(page))
        assertEquals("a tap never waits for the network", 0, reads)
    }

    @Test
    fun uninstalledBetweenTwoLooksIsNotInstalled() {
        install(STUDIO, key)
        known.edit().putStringSet(STUDIO, setOf(sha256)).commit()
        var looks = 0
        val gone = object : ContextWrapper(context) {
            override fun getPackageManager(): PackageManager = context.packageManager.also {
                if (++looks == 2) shadowOf(it).removePackage(STUDIO)
            }
        }
        assertFalse(InstalledStudioApp(gone, STUDIO, { named }, known, isPublished = false).open(page))
        assertTrue("it was there at first", looks > 2)
        assertNull(started())
    }

    /** The account menu asks at every redraw. */
    @Test
    fun askingWhetherItIsInstalledDoesNotAskThePackageManager() = runTest {
        var looks = 0
        val counted = object : ContextWrapper(context) {
            override fun getPackageManager(): PackageManager = context.packageManager.also { looks++ }
        }
        val studio = InstalledStudioApp(counted, STUDIO, { named }, known, isPublished = true)
        repeat(3) { studio.isInstalled }
        assertEquals(0, looks)
        studio.prepare()
        val before = looks
        repeat(3) { assertFalse(studio.isInstalled) }
        assertEquals(before, looks)
        install(STUDIO, key)
        studio.prepare()
        assertTrue("installed meanwhile, and back in front", studio.isInstalled)
    }

    @Test
    fun signedWithTheCertificateTheSiteNamesItOpensThere() = runTest {
        install(STUDIO, key)
        named = setOf(sha256)
        studio.prepare()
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
        val published = studio(isPublished = true)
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
