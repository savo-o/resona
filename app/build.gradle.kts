import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt.android)
    alias(libs.plugins.compose.compiler)
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Ships the English strings.xml inside the APK so "Custom language" can hand the user a template
// that always matches the installed build, instead of reflecting over R.string at runtime.
val copyStringsTemplate by tasks.registering(Copy::class) {
    from(layout.projectDirectory.file("src/main/res/values/strings.xml"))
    into(layout.buildDirectory.dir("generated/i18nAssets"))
    rename { "strings_template.xml" }
}

android {
    namespace = "com.savoo.scclient"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.savoo.scclient"
        minSdk = 26
        targetSdk = 35
        // Canary CI builds override this via -PappVersionCode so each nightly build's
        // BuildConfig.VERSION_CODE keeps increasing without editing this file every run.
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 19
        versionName = "2.1.1"

        buildConfigField("String", "SC_CLIENT_ID_FALLBACK", "\"\"")
        // BETA Telegram import: get these at https://my.telegram.org/apps and put them in local.properties
        // as TELEGRAM_API_ID / TELEGRAM_API_HASH - never commit real values here.
        buildConfigField("String", "TELEGRAM_API_ID", "\"${localProps.getProperty("TELEGRAM_API_ID", "0")}\"")
        buildConfigField("String", "TELEGRAM_API_HASH", "\"${localProps.getProperty("TELEGRAM_API_HASH", "")}\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("release-key.jks")
            storePassword = localProps.getProperty("RELEASE_STORE_PASSWORD", "")
            keyAlias = "Resona"
            keyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD", "")
        }
    }

    buildTypes {
        val release by getting {
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Nightly builds off main, published as GitHub pre-releases by
        // .github/workflows/canary.yml. Same signing key as release but a distinct
        // applicationId/versionName suffix so it can be installed side-by-side.
        create("canary") {
            initWith(release)
            applicationIdSuffix = ".canary"
            versionNameSuffix = "-canary"
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // BETA Telegram import bundles prebuilt TDLib .so per ABI (~16-23MB each). Split into
    // per-ABI APKs so a device only downloads its own native lib instead of both.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    kotlin {
        jvmToolchain(17)
    }

    packaging {
        resources.excludes.add("/META-INF/{AL2.0,LGPL2.1}")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    sourceSets.getByName("main") {
        assets.srcDir(copyStringsTemplate)
    }
    sourceSets.getByName("debug") {
        assets.srcDir("$projectDir/schemas")
    }
}

kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

tasks.named("preBuild") {
    dependsOn(copyStringsTemplate)
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.navigation.compose)

    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.jsoup)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.common)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    kapt(libs.room.compiler)
    implementation(libs.room.paging)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)

    implementation(libs.coil.compose)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.haze)

    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("androidx.compose.ui:ui-text-google-fonts:1.6.0")
    implementation("sh.calvin.reorderable:reorderable:3.1.0")

    implementation(libs.datastore.preferences)
    implementation(libs.security.crypto)
    implementation(libs.biometric)
    implementation(libs.fragment.ktx)

    implementation(libs.work.runtime.ktx)
    implementation(libs.hilt.work)
    kapt(libs.androidx.hilt.compiler)

    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.test.core)
}
