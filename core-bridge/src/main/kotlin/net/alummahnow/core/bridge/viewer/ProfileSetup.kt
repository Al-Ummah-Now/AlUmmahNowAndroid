package net.alummahnow.core.bridge.viewer

/** Personal, account-bound requests. Only a missing current profile warrants onboarding. */
interface ProfileSetup {
    suspend fun profile(): ViewerProfile
    suspend fun createProfile(displayName: String)
}
