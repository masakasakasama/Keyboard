plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.mozckbd"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.mozckbd"
        minSdk = 31          // Android 12 以上
        targetSdk = 36
        versionCode = (System.getenv("VC") ?: "1").toInt()
        versionName = "0.1.$versionCode"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    signingConfigs { getByName("debug") { storeFile = file("debug.keystore"); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" } }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    androidResources { noCompress += listOf("xz", "kp") }
    packaging { jniLibs.useLegacyPackaging = true; dex.useLegacyPackaging = true }  // ダウンロードを小さくするため圧縮して入れる
    lint { checkReleaseBuilds = false }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2"); it.jvmArgs("-Djava.library.path=" + rootDir + "/build-host", "-Xmx3g"); it.testLogging { showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } } } }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }
dependencies {
    implementation("org.tukaani:xz:1.10")  // 辞書を取り出す（0BSD）
    implementation("androidx.autofill:autofill:1.1.0")  // 自動入力の候補の見た目を伝える（Apache 2.0）
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}
