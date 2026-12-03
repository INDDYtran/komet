import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Optionales Release-Signing: liegt keine keystore.properties im Repo-Root, wird ohne
// Signing-Config gebaut (Debug-APK für Sideload, CI ohne Secrets). Die Datei ist
// gitignored und enthält nur Pfade und Passwörter, nie den Keystore selbst.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) }
}

android {
    namespace = "de.komet.chat"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.komet.chat"
        minSdk = 28
        targetSdk = 35
        versionCode = 6
        versionName = "0.3.2"
    }

    signingConfigs {
        if (keystoreFile.exists()) {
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
            // R8 schrumpft die 33 MB DEX aus dem Debug-Build deutlich; die Keep-Regeln
            // für LiteRT-LM (JNI) und Room stehen in proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystoreFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    // Ein Gerät braucht nur seine eigene ABI. Die Universal-APK bleibt erhalten, damit
    // Sideload und Emulator weiter mit einer einzigen Datei funktionieren.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
        jniLibs.useLegacyPackaging = true
    }
}

// Kotlin 2.3 hat kotlinOptions entfernt, das Ziel steht jetzt im compilerOptions-DSL.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Schemata werden eingecheckt, damit Schemaänderungen als echte Migrationen sichtbar
// sind statt still alle Chats zu löschen.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.core:core-ktx:1.13.1")

    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // App-Sperre: BiometricPrompt mit Geräte-Credential-Fallback.
    implementation("androidx.biometric:biometric:1.1.0")

    // On-device inference: LiteRT-LM (Gemma 4 E2B/E4B, vision + GPU backend).
    // 0.19.1 statt 0.16.1: das Qwen3-0.6B-Bundle (Turbo) verlangt mindestens 0.18.0,
    // auf aelteren Runtimes bricht der native Lader beim Oeffnen der Datei ab.
    // 0.20.0 geht nicht: die AAR ist Java-25-Bytecode, den D8 in AGP 8.7.3 nicht dexen kann.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")

    testImplementation("junit:junit:4.13.2")
}
