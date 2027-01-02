import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.drhapso.nmpfs"
  compileSdk = 37
  defaultConfig {
    applicationId = "com.drhapso.nmpfs"
    minSdk = 26
    targetSdk = 35
    versionCode = 2
    versionName = "1.1.0"
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("arm64-v8a", "armeabi-v7a", "x86_64")
      isUniversalApk = true
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    jniLibs {
      useLegacyPackaging = true
    }
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

// Automatically copy built APKs to the user's "APKs_Listos" folder.
// Override with -Pnmpfs.apkOutputDir=<path> if building on another machine.
val apkOutputPath: String = providers.gradleProperty("nmpfs.apkOutputDir")
  .orElse("C:/Users/Drhapso/Documents/PROYECTOS IA INDEPENDIENTES/APKs_Listos")
  .get()
val appVersionName: String = android.defaultConfig.versionName ?: "1.0.0"

val copyDebugApkToReady by tasks.registering(Copy::class) {
  from(layout.buildDirectory.dir("outputs/apk/debug")) {
    include("*.apk")
  }
  into(File(apkOutputPath))
  rename("app-(.+)-debug\\.apk", "NMPFS-v$appVersionName-$1.apk")
  rename("app-debug\\.apk", "NMPFS-v$appVersionName-debug.apk")
}

val copyReleaseApkToReady by tasks.registering(Copy::class) {
  from(layout.buildDirectory.dir("outputs/apk/release")) {
    include("*.apk")
  }
  into(File(apkOutputPath))
  rename("app-(.+)-release-unsigned\\.apk", "NMPFS-v$appVersionName-$1-release-unsigned.apk")
  rename("app-(.+)-release\\.apk", "NMPFS-v$appVersionName-$1-release.apk")
  rename("app-release-unsigned\\.apk", "NMPFS-v$appVersionName-release-unsigned.apk")
  rename("app-release\\.apk", "NMPFS-v$appVersionName-release.apk")
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
  finalizedBy(copyDebugApkToReady)
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
  finalizedBy(copyReleaseApkToReady)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.browser)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Core downloader & networking
  implementation(libs.youtubedl.library)
  implementation(libs.youtubedl.ffmpeg)
  implementation(libs.okhttp)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.kotlinx.coroutines.android)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)
}
