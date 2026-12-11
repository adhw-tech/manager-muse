plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.adit.managermuse"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.adit.managermuse"
        minSdk = 29
        targetSdk = 34
        versionCode = 11
        versionName = "0.4-b4.1-approval-monitor"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    kotlinOptions {
        jvmTarget = "1.8"
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        // Pasangan terbukti jalan (MotoWatchdog, Disparpora, Jernih):
        // Kotlin 1.9.24 + Compose compiler 1.5.14. Jangan ubah salah satu saja.
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Wajib: tema memakai parent Theme.MaterialComponents.DayNight.NoActionBar
    implementation("com.google.android.material:material:1.12.0")

    // B2: profil WebView terpisah (AndroidX WebKit). Versi 1.14.0 sudah
    // memuat WebViewCompat.setProfile + WebViewFeature.MULTI_PROFILE.
    implementation("androidx.webkit:webkit:1.14.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
