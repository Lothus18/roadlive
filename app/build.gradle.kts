import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

android {
    namespace = "br.roadlive"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.roadlive"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        // Exigido pelo AppAuth (net.openid:appauth) no AndroidManifest mesclado.
        // Esquema do redirect OAuth: br.roadlive:/oauth2redirect
        manifestPlaceholders["appAuthRedirectScheme"] = "br.roadlive"
    }

    // Assinatura: crie keystore.properties na raiz (veja README). Nunca versione esse arquivo.
    val ksFile = rootProject.file("keystore.properties")
    if (ksFile.exists()) {
        val p = Properties().apply { load(ksFile.inputStream()) }
        signingConfigs {
            create("release") {
                storeFile = file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (ksFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { jniLibs.useLegacyPackaging = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.webkit:webkit:1.12.1")

    // Hilt
    implementation("com.google.dagger:hilt-android:2.52")
    ksp("com.google.dagger:hilt-compiler:2.52")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")

    // Room
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Localização (GNSS real)
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Mapa (MapLibre) — pode ser trocado por Google Maps SDK
    implementation("org.maplibre.gl:android-sdk:11.5.2")

    // RTSP (Media3) — baixa latência
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // Encoder + RTMP (hardware MediaCodec)
    implementation("com.github.pedroSG94.RootEncoder:library:2.5.5")

    // QR Code
    implementation("com.google.zxing:core:3.5.3")

    // Rede / JSON
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // OAuth2 (YouTube/Twitch)
    implementation("net.openid:appauth:0.11.1")

    // FFmpeg — ATENÇÃO: o projeto oficial arthenica/ffmpeg-kit foi descontinuado e seus
    // binários foram removidos do Maven Central. Use um fork mantido (variante full-gpl)
    // ou compile o AAR você mesmo e coloque em app/libs/. Veja README.
    implementation("dev.ffmpegkit-maintained:ffmpeg:8.1.9") // LGPL-3.0, arm64-v8a, sem x264 (ver Ffmpeg.kt)
}
