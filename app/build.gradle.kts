import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) {
        propsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.trailnav.offline"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vkghost.trailnavoffline"
        minSdk = 29
        targetSdk = 36
        versionCode = 10
        versionName = "8.1"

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

    bundle {
        language {
            // Keep all 30 in-app UI translations inside the base APK so switching
            // App Language in Settings works instantaneously and 100% offline.
            enableSplit = false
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

    val hasReleaseSigning = !keystoreProps.getProperty("storeFile").isNullOrBlank()
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            if (hasReleaseSigning) {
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
