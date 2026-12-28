plugins {
    id("aun.android.library")
    id("aun.compose")
}

android {
    namespace = "net.alummahnow.widgets"
    // What the apps' widget tests share.
    sourceSets.getByName("test").kotlin.directories.add("src/test/fixtures")
}

dependencies {
    implementation(project(":core-bridge"))
    implementation(project(":design"))
    implementation(libs.androidx.core.ktx)
    api(libs.androidx.work.runtime)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.work.testing)
}
