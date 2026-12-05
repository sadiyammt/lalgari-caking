plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.telegrambackup"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.telegrambackup"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")

    // নেটওয়ার্ক কলের জন্য (Telegram Bot API)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // ব্যাকগ্রাউন্ড রিট্রাই-সেফ কাজের জন্য (ব্যর্থ আপলোড আবার চেষ্টা করবে)
    implementation("androidx.work:work-runtime-ktx:2.9.0")
}
