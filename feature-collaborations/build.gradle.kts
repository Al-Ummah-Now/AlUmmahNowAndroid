plugins {
    id("aun.android.library")
    id("aun.compose")
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "net.alummahnow.feature.collaborations"
    // Made-up channels and a server of collaborations.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/collab-fixtures")
}

// Channel collaborations in Studio: the Collaborators field of upload and edit, the invitations and joined videos with
// the preview, and the channel settings. The endpoints live in :core-bridge.
dependencies {
    api(project(":core-bridge"))
    implementation(project(":design"))
    implementation(project(":picture"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coil.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.compose.ui.test.junit4)
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}
