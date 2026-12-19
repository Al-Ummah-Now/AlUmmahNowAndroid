package net.alummahnow.feature.passkey

import androidx.credentials.exceptions.publickeycredential.CreatePublicKeyCredentialDomException
import androidx.credentials.exceptions.publickeycredential.GetPublicKeyCredentialDomException
import net.alummahnow.core.bridge.CoreError
import net.alummahnow.core.bridge.ServerFailure
import net.alummahnow.core.bridge.auth.passkey.PasskeyError

@ConsistentCopyVisibility
data class PasskeyDiagnostic internal constructor(
    val type: String,
    val domError: String? = null,
    val status: Int? = null,
    val code: String? = null,
    val stage: String? = null,
    /** The provider's own message, already scrubbed of ids and emails ([PasskeyRequest.scrub]). */
    val providerMessage: String? = null,
    /** The RP id the request named. */
    val rpId: String? = null,
    /** Short SHA-256 of this app's signing certificate, to compare with assetlinks.json. */
    val appSigner: String? = null
) {
    internal fun text(formatStatus: (Int) -> String = Int::toString): String {
        val server = status?.let {
            listOfNotNull("server", stage, formatStatus(it), code).joinToString(" ")
        }
        return listOfNotNull(
            type,
            domError,
            server,
            providerMessage?.let { "provider: $it" },
            rpId?.let { "rp $it" },
            appSigner?.let { "app $it" }
        ).joinToString(" / ")
    }

    internal companion object {
        fun from(error: Exception): PasskeyDiagnostic {
            val platform = (error as? PasskeyError)?.cause
            val platformDetails = (error as? PasskeyError)?.platform
            val dom = when (platform) {
                is CreatePublicKeyCredentialDomException -> platform.domError
                is GetPublicKeyCredentialDomException -> platform.domError
                else -> null
            }
            val server = when (error) {
                is PasskeyError.Rejected -> error.serverFailure ?: ServerFailure(error.status, error.code, null)
                is PasskeyError -> error.serverFailure
                is CoreError -> error.serverFailure
                else -> null
            }
            return PasskeyDiagnostic(
                type = (platform ?: error).javaClass.simpleName.ifEmpty { "Exception" },
                domError = dom?.javaClass?.simpleName,
                status = server?.status ?: (error as? CoreError.Http)?.code,
                code = server?.code?.takeIf { it in knownServerCodes },
                stage = server?.stage,
                providerMessage = platformDetails?.providerMessage,
                rpId = platformDetails?.rpId,
                appSigner = platformDetails?.appSigner
            )
        }

        // Only known protocol codes leave the API layer. An arbitrary string could be an identifier or a token.
        private val knownServerCodes = setOf(
            "email_code_required",
            "exists",
            "feature_off",
            "invalid_client",
            "invalid_credential",
            "invalid_grant",
            "invalid_request",
            "invalid_token",
            "limit",
            "rate_limited",
            "server_error",
            "stale_sign_in",
            "step_up_required"
        )
    }
}
