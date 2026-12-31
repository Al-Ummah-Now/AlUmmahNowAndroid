package net.alummahnow.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.security.MessageDigest
import net.alummahnow.core.bridge.AunLog
import net.alummahnow.core.bridge.links.AppCertificates
import net.alummahnow.core.bridge.links.StudioHandOff

/** The brand's Studio app on this device. */
interface StudioApp {
    val isInstalled: Boolean

    /** Studio's store page, once it is published there; null while it is not. */
    val storeUrl: String?

    /** Opens Studio there. False when it is not installed, or an app with its name is not ours: the website opens then. */
    suspend fun open(page: StudioHandOff): Boolean
}

/**
 * The app [packageName], which is Studio only when it is signed as this app is, or with a certificate the brand's site
 * names for it ([certificates]). QA and production have their own names, so each opens its own.
 */
class InstalledStudioApp(
    private val context: Context,
    private val packageName: String,
    private val certificates: AppCertificates,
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

    override suspend fun open(page: StudioHandOff): Boolean {
        if (!isInstalled || !isOurs()) return false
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

    private suspend fun isOurs(): Boolean {
        if (packages.checkSignatures(context.packageName, packageName) == PackageManager.SIGNATURE_MATCH) return true
        val ours = certificate() in certificates.of(packageName)
        if (!ours) AunLog.w("links", "an app with studio's name is not signed as ours")
        return ours
    }

    /** The one certificate the installed app is signed with; none when it has several signers, which ours never do. */
    @OptIn(ExperimentalStdlibApi::class)
    private fun certificate(): String? {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packages.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION", "PackageManagerGetSignatures")
            packages.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
        }
        return signers?.singleOrNull()?.let { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHexString() }
    }
}
