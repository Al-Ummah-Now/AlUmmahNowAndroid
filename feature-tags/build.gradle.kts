plugins {
    id("aun.android.library")
    id("aun.compose")
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "net.alummahnow.feature.tags"
    // The tag endpoints' answers, for every module that draws the tag box.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/tag-fixtures")
}

// The tag box of every form that takes tags: video edit, upload, bulk edit and live. Its rules live in :core-bridge.
dependencies {
    api(project(":core-bridge"))
    implementation(project(":design"))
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
