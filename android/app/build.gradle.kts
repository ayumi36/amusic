plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.akirou.amusic"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.akr.amusic"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// Firestore needs com.google.type.LatLng and com.google.rpc.Status, which only protolite-well-known-types ships.
// That module also duplicates com.google.protobuf.* classes that NewPipe's protobuf-javalite 4.x
// already has, so it stays excluded below and we add back only its com/google/type/** and rpc classes.
val wktAar by configurations.creating { isTransitive = false }
val wktTypeJar = tasks.register<Zip>("wktTypeJar") {
    archiveFileName.set("wkt-type.jar")
    destinationDirectory.set(layout.buildDirectory.dir("wkt"))
    includeEmptyDirs = false
    from(provider {
        zipTree(zipTree(wktAar.singleFile).matching { include("classes.jar") }.singleFile)
            .matching { include("com/google/type/**", "com/google/rpc/**") }
    })
}

dependencies {
    wktAar("com.google.firebase:protolite-well-known-types:18.0.0@aar")
    implementation(files(wktTypeJar))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation(platform("com.google.firebase:firebase-bom:33.5.1"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore") {
        // NewPipeExtractor brings protobuf-javalite 4.x, which already contains these classes
        exclude(group = "com.google.firebase", module = "protolite-well-known-types")
    }
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    // GPL-3.0-or-later streaming-site extractor used by Spotube and other clients.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
}
