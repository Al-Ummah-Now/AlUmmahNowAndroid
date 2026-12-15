plugins {
    id("aun.android.library")
    id("aun.compose")
}

android { namespace = "net.alummahnow.feature.account" }

// Account sign-in and deletion shared by every signed-in app (viewer, Studio): the browser PKCE sign-in model, the
// delete-account dialog and its view model, and their en/ar copy. Sessions and the deletion protocol live in
// :core-bridge (CoreAccountSession, AccountDeletion).
dependencies {
    api(project(":core-bridge"))
    implementation(project(":design"))
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
