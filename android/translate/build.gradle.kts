plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.mozckbd.translate"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.mozckbd.translate"
        minSdk = 31
        targetSdk = 36
        versionCode = 1      // 翻訳アプリを変えたら増やす（約75MBなので、むやみに増やさない）
        versionName = "1"
        ndk { abiFilters += listOf("arm64-v8a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs { getByName("debug") { storeFile = file("../app/debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" } }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    androidResources { noCompress += "xz" }
    packaging { jniLibs.useLegacyPackaging = true; dex.useLegacyPackaging = true }
    lint { checkReleaseBuilds = false }
}
// foxlet は新しい Kotlin で作られているので、版の確認だけ省く
kotlin { jvmToolchain(21); compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17; freeCompilerArgs.add("-Xskip-metadata-version-check") } }
dependencies {
    implementation(files("libs/foxlet-v0.5.0.aar"))   // fetch.sh が取ってくる
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.tukaani:xz:1.10")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
