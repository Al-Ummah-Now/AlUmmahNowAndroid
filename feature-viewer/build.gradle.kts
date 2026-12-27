plugins {
    id("aun.android.library")
    id("aun.compose")
}

android {
    namespace = "net.alummahnow.feature.viewer"
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/fixtures")
}

// What a signed-in viewer does, as on the website: like, subscribe and the bell, save to playlists and Watch later
// (the watch page's action bar), and the library (history, liked, Watch later, playlists, subscriptions), comments, live chat sending and community posts. Every call
// goes through :core-bridge's ViewerRepository.
dependencies {
    api(project(":core-bridge"))
    implementation(project(":design"))
    implementation(project(":feature-live"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coil.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
