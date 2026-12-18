plugins {
    id("aun.android.application")
    id("aun.compose")
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.play.publisher)
}

val firebaseConfigured = listOf("google-services.json", "src/qa/google-services.json", "src/prod/google-services.json")
    .any { file(it).exists() }
if (firebaseConfigured) apply(plugin = "com.google.gms.google-services")

android {
    sourceSets.getByName("test").kotlin.directories.add("../viewer-mobile/src/test/fixtures")
    namespace = "net.alummahnow.viewer"
    defaultConfig {
        applicationId = "net.alummahnow.app"
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1.0"
        buildConfigField("boolean", "FIREBASE_CONFIGURED", firebaseConfigured.toString())
        // QA seed account for the instrumented QA sign-in (CI passes the password from a secret; skipped when absent).
        testInstrumentationRunnerArguments["qaEmail"] = "qa-creator@delivered.resend.dev"
        System.getenv("QA_SEED_PASSWORD")?.takeIf { it.isNotBlank() }?.let { testInstrumentationRunnerArguments["qaPassword"] = it }
    }
    androidResources { generateLocaleConfig = true }
    // A paused player for the store screenshots (the player UI in its settled state, not a connecting loader).
    sourceSets.getByName("test").kotlin.directories.add("../player/src/test/fixtures")
    // The brand channel's screenshot fixtures and their title-card art (no network in frames).
    sourceSets.getByName("test").kotlin.directories.add("../core-bridge/src/test/fixtures")
    sourceSets.getByName("test").resources.directories.add("../feature-home/src/test/resources")
    // Public native OAuth clients ("Viewer (iOS / Android)" in AlUmmahNowAuth migrations 0013, PKCE required).
    // Client ids are not secrets. The redirect is the custom scheme both clients register (alummahnow://auth/callback).
    productFlavors {
        getByName("qa") {
            buildConfigField("String", "AUTH_ISSUER", "\"https://auth.qa.alummahnow.net\"")
            buildConfigField("String", "AUTH_CLIENT_ID", "\"31389afb-d4f8-4c26-9492-4c77f4d07e65\"")
        }
        getByName("prod") {
            buildConfigField("String", "AUTH_ISSUER", "\"https://auth.alummahnow.net\"")
            buildConfigField("String", "AUTH_CLIENT_ID", "\"567a2cbc-dab8-4d5c-9437-a9e61c7120f5\"")
        }
    }
    // E14-D7: the car metadata and voice-search filter stay out of every build until the Android Auto
    // form factor is opted in on Play Console. -Paun.enableAndroidAuto=true adds the overlay to the build-type
    // source sets, whose manifests MERGE with main (main keeps MainActivity, the service and permissions).
    val enableAndroidAuto = (project.findProperty("aun.enableAndroidAuto") as String?)?.toBoolean() ?: false
    if (enableAndroidAuto) {
        listOf("debug", "release").forEach { buildType ->
            sourceSets.getByName(buildType) {
                manifest.srcFile("src/androidAuto/AndroidManifest.xml")
                res.srcDir("src/androidAuto/res")
            }
        }
    }
}

play {
    // Credentials come from ANDROID_PUBLISHER_CREDENTIALS (CI secret). Never committed.
    track.set("internal")
    defaultToAppBundles.set(true)
}

dependencies {
    implementation(project(":core-bridge"))
    implementation(project(":design"))
    implementation(project(":push"))
    implementation(project(":player"))
    implementation(project(":feature-home"))
    implementation(project(":feature-live"))
    implementation(project(":feature-watch"))
    implementation(project(":feature-duplicates"))
    implementation(project(":feature-account"))
    implementation(project(":feature-viewer"))
    implementation(project(":integrity-play"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.media3.session)
    implementation(libs.media3.cast)
    implementation(libs.compose.material3.window.size)
    implementation(libs.compose.material.icons)
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.browser)
    implementation(libs.coil.compose)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.media3.exoplayer)
    testImplementation(libs.coil.compose)
    testImplementation(libs.roborazzi)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.guava)
}

roborazzi {
    outputDir.set(file("src/test/screenshots"))
}
