plugins {
    id("aun.android.library")
}

android { namespace = "net.alummahnow.push" }

// E22 push for the viewer and Studio phone apps: the FCM token source and the notification shown from a push.
// TV, Instant and Admin never depend on this module (Admin has its own review-alert channel).
dependencies {
    api(project(":core-bridge"))
    implementation(project(":design"))
    // :design's Compose artifacts carry no versions of their own.
    implementation(platform(libs.compose.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
}
