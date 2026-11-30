import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.privatefix.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.privatefix.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.6.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets {
        getByName("androidTest") {
            assets.srcDir("$projectDir/schemas")
        }
    }

    signingConfigs {
        create("release") {
            val propsFile = rootProject.file("keystore.properties")
            if (propsFile.exists()) {
                val props = Properties().apply {
                    propsFile.inputStream().use { load(it) }
                }
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Debug builds install alongside the release-signed com.privatefix.app so
            // instrumentation never replaces (and never clears) the user's install.
            applicationIdSuffix = ".qa"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // Sign only from a private keystore.properties (gitignored). F-Droid rebuilds
            // and signs with its own key; a property-less checkout builds unsigned.
            if (rootProject.file("keystore.properties").exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        /**
         * Same as release (minified, shrinkResources) but signed and profileable so the
         * BaselineProfileRule instrumented test can collect a startup profile from it.
         * Not shipped.
         */
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
            // Baseline-profile collection runs against this unminified build; the shipped
            // release is minified, so regenerate profiles against the release if names differ.
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    ksp {
        arg("room.schemaLocation", "$projectDir/schemas")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            // Keep a universal sideload fallback; prefer the per-ABI APK for size.
            isUniversalApk = true
        }
    }
}

configurations.matching { it.name.contains("AndroidTest") }.configureEach {
    // room-testing 2.8.5 ships serializers generated against 1.8.1, while the app
    // runtime consistently resolves 1.7.3. Keep the instrumentation classpath on
    // the matching serialization runtime so migration schema parsing does not
    // throw AbstractMethodError on API 37.
    resolutionStrategy.force(
        "org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0",
        "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:1.13.0",
        "org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0",
        "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.13.0",
        "org.jetbrains.kotlinx:kotlinx-serialization-bom:1.13.0",
    )
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.paging.runtime.ktx)
    implementation(libs.androidx.paging.compose)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.profileinstaller)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.paging.testing)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    // Compose UI test pulls Espresso 3.5.0 transitively; its UiController calls the
    // removed InputManager.getInstance() on API 36/37. 3.7.0 is the upstream fix.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-idling-resource:3.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-contrib:3.7.0")
    debugImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.room:room-testing:${libs.versions.room.get()}")
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.androidx.paging.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

/**
 * Release-size regression gate. SQLCipher ships native libraries per ABI.
 * Universal APK must stay ≤30 MB; the arm64 split must stay ≤15 MB.
 * Run `:app:verifyApkSize` after release changes.
 */
tasks.register("verifyApkSize") {
    dependsOn("assembleRelease")
    doLast {
        val dir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
        val universal = dir.resolve("app-universal-release.apk")
        val arm64 = dir.resolve("app-arm64-v8a-release.apk")
        check(universal.exists()) { "Universal release APK is missing: ${universal.absolutePath}" }
        check(arm64.exists()) { "arm64 release APK is missing: ${arm64.absolutePath}" }
        check(universal.length() <= 30_000_000L) {
            "Universal APK is ${universal.length()} bytes, above 30 MB."
        }
        check(arm64.length() <= 15_000_000L) {
            "arm64 APK is ${arm64.length()} bytes, above 15 MB."
        }
        println("APK sizes OK: universal=${universal.length()} bytes; arm64=${arm64.length()} bytes.")
    }
}
