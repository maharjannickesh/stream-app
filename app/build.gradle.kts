import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Gitignored; absent on a fresh clone, in which case every value is empty and the build still works.
val secrets = Properties().apply {
    val file = rootProject.file("secrets.properties")
    if (file.isFile) file.reader().use { load(it) }
}

fun secret(name: String): String {
    val value = secrets.getProperty(name, "").trim()
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

android {
    namespace = "com.nickesh.streamapp"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nickesh.streamapp"
        minSdk = 28
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        // Changes on every build, so the catalog-index snapshot is keyed to this exact build and a
        // code change (e.g. to the matcher's key logic) rebuilds it, even when sideloading keeps
        // versionCode at 1. See CatalogSnapshot.FORMAT_VERSION.
        buildConfigField("long", "BUILD_TIME_MS", "${System.currentTimeMillis()}L")
        listOf("TMDB_KEY", "XTREAM_HOST", "XTREAM_USER", "XTREAM_PASS").forEach {
            buildConfigField("String", it, secret(it))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(21)
}

// Small enough that XtreamClientTest's large-list test fails if the response is buffered whole.
tasks.withType<Test>().configureEach {
    maxHeapSize = "256m"
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3) // Text only
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.tvprovider)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.ui)
    implementation(libs.nanohttpd)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
}
