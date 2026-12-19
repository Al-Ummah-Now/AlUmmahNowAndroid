# Credential Manager finds its Play services provider by reflection (androidx.credentials docs).
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }

# Keep the exception type names displayed in passkey diagnostics in Play builds.
-keepnames class * extends androidx.credentials.exceptions.CreateCredentialException
-keepnames class * extends androidx.credentials.exceptions.GetCredentialException
-keepnames class * extends androidx.credentials.exceptions.domerrors.DomError
-keepnames class * extends net.alummahnow.core.bridge.CoreError
-keepnames class * extends net.alummahnow.core.bridge.auth.passkey.PasskeyError
