import java.util.Properties

plugins {
    id("com.android.application")
}

// Signaturschlüssel (nicht im Git): keystore.properties neben settings.gradle.kts
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "de.pocketmusic.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "de.pocketmusic.app"
        minSdk = 21
        targetSdk = 34
        versionCode = 1002
        versionName = "0.10.2"
        // Zeitstempel aus scripts/publish-apk.sh, daran erkennt die App Updates
        buildConfigField("long", "BUILD_ID", providers.gradleProperty("buildId").getOrElse("0") + "L")
    }

    signingConfigs {
        create("release") {
            if (signing.isNotEmpty()) {
                storeFile = rootProject.file(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (signing.isNotEmpty()) "release" else "debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    buildFeatures { buildConfig = true }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "3g" }
        }
    }
    lint {
        fatal += "NewApi"
        disable += "OldTargetApi"
        abortOnError = true
    }
}

// Nur für Tests, die App selbst hat keine Abhängigkeiten
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("com.google.zxing:core:3.5.3") // liest im Test den eigenen QR-Code
}
