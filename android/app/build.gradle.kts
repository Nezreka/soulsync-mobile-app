plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "net.ssync.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "net.ssync.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 83
        versionName = "1.0.27"
    }

    // releases are signed with one key so an installed app updates in place.
    // ci hands that key over as a file (SOULSYNC_KEYSTORE); a local build
    // without it uses this pc's debug key, which is the same key.
    val releaseKeystore = System.getenv("SOULSYNC_KEYSTORE")?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    flavorDimensions += "environment"
    productFlavors {
        create("staging") {
            dimension = "environment"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            buildConfigField("String", "CONNECT_BASE_URL", "\"https://soulsync-connect-staging.fly.dev\"")
        }
        create("prod") {
            dimension = "environment"
            buildConfigField("String", "CONNECT_BASE_URL", "\"https://connect.ssync.net\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core:connect"))
    implementation(project(":core:storage"))
    implementation(project(":core:network"))
    implementation(project(":core:player"))
    implementation(project(":feature:pairing"))

    implementation(libs.androidx.core.ktx)
    // installs the baseline profile (src/main/baseline-prof.txt, and the ones compose ships) so
    // android precompiles the interface code instead of interpreting it: on a shield the app ran
    // interpreted, which was most of why the tv felt laggy
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)
    implementation(libs.coil.compose)
    implementation(libs.lottie.compose)
    implementation(libs.kotlinx.coroutines.android)
    // codes to scan (QrCode.kt)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    // games: the server-hosted game stream (WebRTC: low-latency video + audio, input over a data channel).
    // this build of it takes HEVC, which HDR and 4K come in, and more than two channels of sound
    implementation("io.github.webrtc-sdk:android:150.7871.10")

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // android's org.json is a stub on the jvm: the real one, for tests of what the app saves
    testImplementation("org.json:json:20240303")
}
