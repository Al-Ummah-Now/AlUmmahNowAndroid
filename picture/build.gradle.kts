plugins {
    id("aun.android.library")
}

android { namespace = "net.alummahnow.picture" }

// The picture of every ExoPlayer in the apps. Apart from :player, so that Studio does not take in the playback service and Cast.
dependencies {
    api(libs.media3.exoplayer)
}
