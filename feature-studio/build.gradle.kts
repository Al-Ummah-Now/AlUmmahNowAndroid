plugins {
    id("aun.android.library")
    id("aun.compose")
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "net.alummahnow.feature.studio"
    // The brand channel's screenshot fixtures: one source of videos, views and dates for every module that draws them.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/fixtures")
    // The tag endpoints' answers.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/tag-fixtures")
    // Draws widgets as a launcher does.
    sourceSets.getByName("test").kotlin.directories.add("../widget-parts/src/test/fixtures")
    // Made-up channels and a server of collaborations.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/collab-fixtures")
}

dependencies {
    implementation(project(":core-bridge"))
    implementation(project(":design"))
    implementation(project(":feature-tags"))
    implementation(project(":feature-collaborations"))
    api(project(":widget-parts"))
    api(project(":feature-passkey"))
    api(project(":feature-account"))
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.work.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.turbine)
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
