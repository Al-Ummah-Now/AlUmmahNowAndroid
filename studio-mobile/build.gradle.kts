plugins {
    id("aun.android.application")
    id("aun.compose")
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.play.publisher)
}

val firebaseConfigured = firebaseConfigured("studio")
if (firebaseConfigured) apply(plugin = "com.google.gms.google-services")

android {
    namespace = "net.alummahnow.studio"
    defaultConfig {
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0"
        buildConfigField("boolean", "FIREBASE_CONFIGURED", firebaseConfigured.toString())
        // QA seed account for the instrumented QA flow (CI passes the password from a secret; skipped when absent).
        testInstrumentationRunnerArguments["qaEmail"] = "qa-creator@delivered.resend.dev"
        System.getenv("QA_SEED_PASSWORD")?.takeIf { it.isNotBlank() }?.let { testInstrumentationRunnerArguments["qaPassword"] = it }
    }
    androidResources { generateLocaleConfig = true }
    // The brand channel's screenshot fixtures: one source of videos, views and dates for every module that draws them.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/fixtures")
    // Made-up channels and a server of collaborations.
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/collab-fixtures")
    // Device-test helpers the apps share (typePassword).
    sourceSets.getByName("androidTest").kotlin.directories.add("../core-bridge/src/androidTest/fixtures")
}

play {
    track.set("internal")
    defaultToAppBundles.set(true)
}

dependencies {
    implementation(project(":core-bridge"))
    implementation(project(":feature-account"))
    implementation(project(":feature-viewer"))
    implementation(project(":integrity-play"))
    implementation(project(":design"))
    implementation(project(":push"))
    implementation(project(":feature-upload"))
    implementation(project(":feature-studio"))
    implementation(project(":feature-tags"))
    implementation(project(":feature-collaborations"))
    implementation(project(":feature-duplicates"))
    implementation(project(":feature-playlist-suggest"))
    implementation(project(":feature-editor"))
    implementation(libs.androidx.browser)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime)
    implementation(libs.firebase.messaging)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.coil.compose)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}
