plugins {
    id("aun.android.library")
    id("aun.compose")
}

android {
    namespace = "net.alummahnow.widgets"
}

dependencies {
    implementation(project(":design"))
}
