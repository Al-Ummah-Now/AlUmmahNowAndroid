plugins {
    id("aun.android.library")
    id("aun.compose")
}

android {
    namespace = "net.alummahnow.widgets"
}

dependencies {
    implementation(project(":core-bridge"))
    implementation(project(":design"))
    implementation(libs.androidx.core.ktx)
    api(libs.androidx.work.runtime)
}
