package net.alummahnow.core.bridge.auth.passkey

import net.alummahnow.core.bridge.ServerFailure

/**
 * Native passkeys (AUTH-PASSKEYS, "Native apps"): the app calls the platform passkey API itself (Credential Manager
 * on Android), so Google Password Manager, 1Password and other providers, security keys and a phone by QR all work
 * without a browser. The browser sign-in (Custom Tabs + PKCE) stays as "Sign in another way".
 */

/** A server challenge: [optionsJson] is the WebAuthn options JSON to hand to the platform as-is. */
data class PasskeyChallenge(val challengeId: String, val optionsJson: String)

/** A passkey the server stored for the signed-in account. */
data class RegisteredPasskey(val id: String, val name: String?, val createdAt: String?)

/**
 * The platform passkey API (Credential Manager on Android). A seam: tests pass a fake. Both calls take the
 * server's options JSON and return the platform's response JSON (`AuthenticationResponseJSON` /
 * `RegistrationResponseJSON`). They throw [PasskeyError] ([PasskeyError.Cancelled] when the person closed the sheet).
 */
interface PasskeyAuthenticator {
    /** False where this device can't use passkeys at all; the app then hides the passkey buttons. */
    val isSupported: Boolean

    suspend fun signIn(requestJson: String): String

    suspend fun create(requestJson: String): String
}

/** What can go wrong with a passkey, from the platform or the auth server. Network failures stay [net.alummahnow.core.bridge.CoreError]. */
sealed class PasskeyError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    var serverFailure: ServerFailure? = null
        internal set

    /** What the platform authenticator knew when it failed (no ids or personal data); for diagnostics. */
    var platform: PasskeyPlatformDetails? = null

    /**
     * The person closed the OS sheet. The app says nothing on screen. Providers also report "closed after my own error
     * screen" this way, so [cause] (the platform exception) still goes into the diagnostics log.
     */
    class Cancelled(cause: Throwable? = null) : PasskeyError("cancelled", cause)

    /** No passkey for this app on the device or in any provider. The app offers "Sign in another way". */
    class NoCredential(cause: Throwable? = null) : PasskeyError("no credential", cause)

    /** This device or provider can't use or save passkeys. */
    class Unsupported(cause: Throwable? = null) : PasskeyError("unsupported", cause)

    /** Registration: this provider already holds a passkey for the account (`excludeCredentials`). */
    class AlreadyRegistered(cause: Throwable? = null) : PasskeyError("already registered", cause)

    /** Registration: the account's last sign-in is too old (`auth_time` over 15 minutes). Sign in again, then retry. */
    class StepUpRequired : PasskeyError("step_up_required")

    /** 429. [retryAfterSeconds] from `Retry-After` when the server sent it. */
    class RateLimited(val retryAfterSeconds: Long?) : PasskeyError("rate limited")

    /** The server refused the request or the passkey ([code] is its `error`). */
    class Rejected(val code: String?, val status: Int) : PasskeyError("rejected: $code ($status)")

    /** Anything else from the platform (bad options, provider failure). */
    class Failed(cause: Throwable? = null) : PasskeyError("failed", cause)
}

/**
 * Safe context for a platform failure: the RP id the request named, a short SHA-256 of the certificate this app is
 * signed with (what providers check against `/.well-known/assetlinks.json`), and the provider's own message with ids
 * and emails removed.
 */
data class PasskeyPlatformDetails(val rpId: String? = null, val appSigner: String? = null, val providerMessage: String? = null)
