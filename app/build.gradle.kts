plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.wydatki"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.wydatki"
        minSdk = 26
        targetSdk = 37
        val githubRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 13
        val buildChannel = System.getenv("APP_BUILD_CHANNEL") ?: "public"

        // Numer TEST jest zawsze wyższy od dotychczasowej wersji publicznej,
        // a kolejne uruchomienia workflow tworzą kolejne wersje aktualizacyjne.
        versionCode = if (buildChannel == "test") 1000 + githubRunNumber else 13
        versionName = if (buildChannel == "test") "TEST-$githubRunNumber" else "1.0.13"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "GITHUB_OWNER", "\"janczesko12\"")
        buildConfigField("String", "GITHUB_REPO", "\"Wydatki\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }


    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")

    implementation(platform("androidx.compose:compose-bom:2026.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation(platform("com.google.firebase:firebase-bom:34.16.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-storage")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation("androidx.biometric:biometric:1.2.0-alpha05")

    // WorkManager is used for periodic local and Firebase backups.
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    testImplementation("junit:junit:4.13.2")
}
