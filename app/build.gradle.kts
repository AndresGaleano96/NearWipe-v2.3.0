plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.nearwipe.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.nearwipe.app"
        // ChaCha20-Poly1305 está disponible en Android desde API 29 (Conscrypt).
        minSdk = 29
        targetSdk = 34
        versionCode = 5
        versionName = "2.3.0"
    }

    signingConfigs {
        // Solo se configura si existe el keystore local (no se sube al repositorio).
        // Genera el tuyo: ver README ("Compilar desde el código fuente").
        if (file("keystore/nearwipe-release.jks").exists()) {
            create("release") {
                storeFile = file("keystore/nearwipe-release.jks")
                storePassword = System.getenv("NW_STORE_PASS") ?: "nearwipe-local"
                keyAlias = "nearwipe"
                keyPassword = System.getenv("NW_KEY_PASS") ?: "nearwipe-local"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (file("keystore/nearwipe-release.jks").exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.all { it.maxHeapSize = "512m" }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.2")

    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Persistence (audit log)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Tests unitarios (vectores cripto compartidos con el dispositivo de referencia)
    testImplementation("junit:junit:4.13.2")
}
