plugins {
    id("aun.android.library")
    id("aun.compose")
}

android {
    namespace = "net.alummahnow.player"
    sourceSets.getByName("test").kotlin.directories.add("src/test/fixtures")
    // The red and the blue clip of the emulator test
    sourceSets.getByName("test").resources.directories.add("../viewer-mobile/src/androidTest/assets")
}

dependencies {
    api(project(":core-bridge"))
    implementation(project(":picture"))
    implementation(project(":design"))
    api(libs.media3.exoplayer)
    api(libs.media3.session)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui.compose)
    implementation(libs.media3.ui)
    implementation(libs.media3.cast)
    implementation(libs.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.media3.test.utils)
    testImplementation(libs.media3.test.utils.robolectric)
}
