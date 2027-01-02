import java.util.Properties

/** Identifiant Google pour l'association par code, lu dans google.properties (jamais dans le code). */
val google = Properties().apply { rootProject.file("google.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
fun google(k: String) = "\"" + google.getProperty(k, "").trim().filter { it.isLetterOrDigit() || it in "-_." } + "\""

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** Clé de signature, gardée hors du projet. Sans elle, l'APK sort non signé. */
val keyDir = rootProject.file("../Seance-cle")
val key = Properties().apply { keyDir.resolve("signature.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.seance.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.seance.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "0.10.1"
        buildConfigField("String", "GOOGLE_ID", google("client_id"))
        buildConfigField("String", "GOOGLE_SECRET", google("client_secret"))
    }
    signingConfigs {
        if (!key.isEmpty) create("seance") {
            storeFile = keyDir.resolve(key.getProperty("storeFile"))
            storeType = "PKCS12"
            storePassword = key.getProperty("password")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("seance")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    lint { checkReleaseBuilds = false }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
