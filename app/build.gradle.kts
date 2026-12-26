plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.trailnav.offline"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.trailnav.offline"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Note: AGP forbids setting defaultConfig.ndk.abiFilters simultaneously with splits.abi.
        // ABI filtering is enforced exclusively via splits.abi + packaging.jniLibs.excludes below
        // so that arm64-v8a, x86_64, and universal APKs only ever contain arm64-v8a and x86_64.
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    packaging {
        jniLibs {
            excludes += listOf(
                "lib/armeabi-v7a/**",
                "lib/x86/**",
                "lib/armeabi/**",
                "lib/mips/**",
                "lib/mips64/**"
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        noCompress += listOf("pmtiles", "mbtiles", "pbf")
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

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.documentfile)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.kotlinx.coroutines.android)

    // MapLibre Native Android (offline vector/raster tiles, native PMTiles support)
    implementation(libs.maplibre.android.sdk)

    // Android Auto (AndroidX Car App Library)
    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)

    // FusedLocationProvider (with LocationManager fallback for de-Googled / AOSP devices)
    implementation(libs.play.services.location)

    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
