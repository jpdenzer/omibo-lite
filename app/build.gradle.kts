import java.text.SimpleDateFormat
import java.util.Date
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.omibolite"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.omibolite"
        minSdk = 26
        targetSdk = 35
        // The version being worked towards. Test (debug) builds add a timestamp suffix.
        versionCode = 6
        versionName = "0.1.5"
    }

    // Release signing is optional. Maintainers keep the key OUTSIDE the repo and point
    // to it with -PomiboSigningProps=/path/to.properties or the default location below.
    // Without it, `assembleRelease` produces an unsigned APK.
    val signingPropsFile = file(
        (findProperty("omiboSigningProps") as String?)
            ?: "${System.getProperty("user.home")}/.android-release/omibo-lite.properties"
    )
    val releaseSigning = if (signingPropsFile.isFile) {
        val props = Properties().apply { signingPropsFile.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    } else null

    buildTypes {
        debug {
            // Installs alongside the release, with its own label, and each build
            // gets a unique, sortable version like 0.1.5-test.1209.1215 (MMdd.HHmm).
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-test." + SimpleDateFormat("MMdd.HHmm").format(Date())
            resValue("string", "app_name", "Omibo Lite Test")
        }
        release {
            resValue("string", "app_name", "Omibo Lite")
            signingConfig = releaseSigning
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
    // Reproducible, tracker-free builds: no dependency metadata blob in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

// Name APKs after their version, e.g. omibo-lite-0.1.5-test.1209.1215.apk / omibo-lite-0.1.5.apk.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val name = output.versionName.map { "omibo-lite-$it.apk" }
            (output as? com.android.build.api.variant.impl.VariantOutputImpl)?.outputFileName?.set(name)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    // QR encoding only (Apache-2.0, pure Java, no network access).
    implementation(libs.zxing.core)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
