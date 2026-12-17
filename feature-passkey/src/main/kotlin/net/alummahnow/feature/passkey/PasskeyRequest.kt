package net.alummahnow.feature.passkey

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The server's WebAuthn options JSON on its way to Credential Manager, and the safe facts the passkey diagnostics show
 * when a provider refuses it.
 */
internal object PasskeyRequest {
    /** Transport names every Credential Manager provider and Play services version understands. */
    private val knownTransports = setOf("usb", "nfc", "ble", "internal", "hybrid")

    /**
     * [json] with what providers may refuse taken out, otherwise unchanged:
     * - an empty `hints` list (WebAuthn Level 3; older Play services and some providers don't parse it);
     * - transport names a provider may not know, in `excludeCredentials` / `allowCredentials` (they are only hints;
     *   older Play services fail the whole request on an unknown one), and the list itself when nothing is left.
     * JSON that does not parse is returned as is: Credential Manager rejects it with its own error.
     */
    fun sanitize(json: String): String {
        val root = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return json
        }
        var changed = dropEmptyHints(root)
        for (key in listOf("excludeCredentials", "allowCredentials")) {
            val list = root.optJSONArray(key) ?: continue
            for (i in 0 until list.length()) {
                list.optJSONObject(i)?.let { if (keepKnownTransports(it)) changed = true }
            }
        }
        return if (changed) root.toString() else json
    }

    private fun dropEmptyHints(root: JSONObject): Boolean {
        val hints = root.opt("hints") as? JSONArray ?: return false
        if (hints.length() != 0) return false
        root.remove("hints")
        return true
    }

    /** Leaves only [knownTransports] in a credential descriptor; true when something was taken out. */
    private fun keepKnownTransports(descriptor: JSONObject): Boolean {
        val transports = descriptor.optJSONArray("transports") ?: return false
        val kept = (0 until transports.length()).map { transports.optString(it, "") }.filter { it in knownTransports }
        if (kept.size == transports.length()) return false
        if (kept.isEmpty()) descriptor.remove("transports") else descriptor.put("transports", JSONArray(kept))
        return true
    }

    /** The RP id the options name: `rp.id` (create) or `rpId` (get). A domain, never personal data. */
    fun rpId(json: String): String? = try {
        val root = JSONObject(json)
        (root.optJSONObject("rp")?.optString("id") ?: root.optString("rpId")).takeIf { !it.isNullOrBlank() }
            ?.takeIf { domain.matches(it) }
    } catch (_: JSONException) {
        null
    }

    /**
     * A provider's error message, safe to show and report: emails, URLs' paths and queries, and anything shaped like
     * an id or a key (a run of 16+ letters, digits, `-`, `_`, `+`, `/` or `=`) are replaced; at most 160 characters.
     */
    fun scrub(message: CharSequence?): String? {
        val text = message?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val scrubbed = text
            .replace(email, "<email>")
            .replace(urlTail, "$1")
            .replace(token, "<id>")
            .replace(whitespace, " ")
        return if (scrubbed.length <= MAX_MESSAGE) scrubbed else scrubbed.take(MAX_MESSAGE - 1) + "…"
    }

    /**
     * SHA-256 of the certificate this app is signed with, shortened the way the release notes write it
     * (`63:C1:67:17…BA:60`): the fingerprint providers compare with `/.well-known/assetlinks.json`. Public, not personal.
     */
    fun appSigner(context: Context): String? = try {
        signerCertificate(context)?.let(::shortFingerprint)
    } catch (_: Exception) {
        null
    }

    /** SHA-256 of [certificate] as `AA:BB:CC:DD…YY:ZZ` (first four and last two bytes). */
    fun shortFingerprint(certificate: ByteArray): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(certificate).map { hex(it) }
        return bytes.take(4).joinToString(":") + "…" + bytes.takeLast(2).joinToString(":")
    }

    private fun signerCertificate(context: Context): ByteArray? {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            ).signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
        }
    }

    /** A byte as two upper-case hex digits. An identifier, so always Latin, never localized. */
    private fun hex(b: Byte): String {
        val v = b.toInt() and 0xFF
        return "${HEX[v shr 4]}${HEX[v and 0x0F]}"
    }

    private const val HEX = "0123456789ABCDEF"
    private const val MAX_MESSAGE = 160
    private val domain = Regex("^[A-Za-z0-9.-]{1,253}$")
    private val email = Regex("[^\\s@]+@[^\\s@]+")
    private val urlTail = Regex("(https?://[^/\\s?#]+)[^\\s]*")
    private val token = Regex("[A-Za-z0-9_+/=-]{16,}")
    private val whitespace = Regex("\\s+")
}
