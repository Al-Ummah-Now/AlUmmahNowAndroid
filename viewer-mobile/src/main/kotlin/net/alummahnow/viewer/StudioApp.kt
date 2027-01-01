package net.alummahnow.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import java.security.MessageDigest
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.links.AppCertificates
import net.alummahnow.core.bridge.links.StudioHandOff

/** The brand's Studio app on this device. */
interface StudioApp {
    val isInstalled: Boolean

    /** Studio's store page, once it is published there; null while it is not. */
    val storeUrl: String?

    /** Finds out whether the app is ours, where that takes the network, before anyone taps: [open] answers at once. */
    suspend fun prepare()

    /** Opens Studio there. False when it is not installed, or is not known to be ours: the website opens then. */
    fun open(page: StudioHandOff): Boolean
}

/**
 * The app [packageName], which is Studio only when it is signed as this app is, or with a certificate the brand's site
 * names for it ([certificates], kept in [known] so that it is read once, not at every tap). QA and production have their
 * own names, so each opens its own.
 */
class InstalledStudioApp(
    private val context: Context,
    private val packageName: String,
    private val certificates: AppCertificates,
    private val known: SharedPreferences,
    isPublished: Boolean
) : StudioApp {
    private val packages get() = context.packageManager

    override val isInstalled: Boolean
        get() = try {
            packages.getApplicationInfo(packageName, 0).enabled
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }

    override val storeUrl = if (isPublished) "https://play.google.com/store/apps/details?id=$packageName" else null

    /** The certificate the site was asked about since this app started: once, so one it stopped naming is not trusted for ever. */
    private var asked: String? = null

    override suspend fun prepare() {
        if (!isInstalled || isSignedAsWeAre()) return
        val certificate = certificate()?.takeIf { it != asked } ?: return
        val named = certificates.of(packageName) ?: return
        asked = certificate
        known.edit { putStringSet(packageName, named) }
    }

    override fun open(page: StudioHandOff): Boolean {
        if (!isInstalled) return false
        if (!isSignedAsWeAre() && !isNamed()) {
            AunLog.w("links", "an app with studio's name is not known to be ours")
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(page.url))
            .setPackage(packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(StudioHandOff.EXTRA_UPLOAD, page.upload)
        page.accountId?.let { intent.putExtra(StudioHandOff.EXTRA_ACCOUNT, it) }
        return try {
            context.startActivity(intent)
            true
        } catch (error: ActivityNotFoundException) {
            AunLog.w("links", "studio did not open", "type" to error.javaClass.simpleName)
            false
        }
    }

    private fun isSignedAsWeAre() = packages.checkSignatures(context.packageName, packageName) == PackageManager.SIGNATURE_MATCH

    private fun isNamed() = certificate() in known.getStringSet(packageName, null).orEmpty()

    /**
     * The one certificate the installed app is signed with; none when it has several signers, which ours never do, or when
     * the app was uninstalled just now.
     */
    @OptIn(ExperimentalStdlibApi::class)
    private fun certificate(): String? {
        val signers = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packages.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION", "PackageManagerGetSignatures")
                packages.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
        return signers?.singleOrNull()?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHexString() }
    }
}
