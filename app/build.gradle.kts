plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val githubRepo: String = (
    System.getenv("GITHUB_REPOSITORY")?.takeIf { it.isNotBlank() }
        ?: (project.findProperty("KOMADRIFT_GITHUB_REPO") as String?)
        ?: "SoloMooRe/KomaDrift"
    ).trim()

val releaseVersionName: String = (
    System.getenv("RELEASE_VERSION_NAME")?.takeIf { it.isNotBlank() }
        ?: "1.10.1"
    ).removePrefix("v")

val releaseVersionCode: Int = (
    System.getenv("RELEASE_VERSION_CODE")?.toIntOrNull()
        ?: 18
    )

android {
    namespace = "com.mangaflow.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.komadrift.app"
        minSdk = 24
        targetSdk = 35
        versionCode = releaseVersionCode
        versionName = releaseVersionName

        buildConfigField("String", "GITHUB_REPO", "\"${githubRepo.replace("\"", "")}\"")

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE")?.takeIf { it.isNotBlank() } ?: "mangaflow-release.jks"
            val ksFile = file(ksPath)
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "mangaflow_keystore_2026"
                keyAlias = System.getenv("KEY_ALIAS") ?: "mangaflow"
                keyPassword = System.getenv("KEY_PASSWORD") ?: "mangaflow_keystore_2026"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val relSign = signingConfigs.getByName("release")
            if (relSign.storeFile?.exists() == true) {
                signingConfig = relSign
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")

    implementation("androidx.navigation:navigation-compose:2.8.2")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Networking & Parsing
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jsoup:jsoup:1.18.1")

    // Images
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Room database (offline library, categories, progress, downloads)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Unit testing
    testImplementation("junit:junit:4.13.2")
}
