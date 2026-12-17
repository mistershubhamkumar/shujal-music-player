import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.shujal.musicplayer"
    minSdk = 24
    targetSdk = 36

    val resolvedVersionCode = (findProperty("APP_VERSION_CODE")?.toString()
      ?: System.getenv("APP_VERSION_CODE"))?.toIntOrNull()?.coerceAtLeast(1) ?: 1
    val resolvedVersionName = (findProperty("APP_VERSION_NAME")?.toString()
      ?: System.getenv("APP_VERSION_NAME"))?.takeIf { it.isNotBlank() } ?: "1.0"
    val resolvedGithubRepo = (findProperty("GITHUB_REPO")?.toString()
      ?: System.getenv("GITHUB_REPO"))?.trim()?.takeIf { it.isNotBlank() }
      ?: "mistershubhamkumar/shujal-music-player"
    val normalizedGithubRepo = resolvedGithubRepo
      .removePrefix("https://github.com/")
      .removeSuffix(".git")
      .trim('/')
    val repoParts = normalizedGithubRepo.split("/").filter { it.isNotBlank() }
    val resolvedPagesBase = if (repoParts.size == 2) {
      "https://${repoParts[0]}.github.io/${repoParts[1]}"
    } else {
      ""
    }
    val resolvedUpdateJsonUrl = if (resolvedPagesBase.isNotEmpty()) "$resolvedPagesBase/update.json" else ""
    val resolvedDownloadPageUrl = if (resolvedPagesBase.isNotEmpty()) "$resolvedPagesBase/" else ""

    versionCode = resolvedVersionCode
    versionName = resolvedVersionName

    buildConfigField("String", "GITHUB_REPO", "\"$normalizedGithubRepo\"")
    buildConfigField("String", "UPDATE_JSON_URL", "\"$resolvedUpdateJsonUrl\"")
    buildConfigField("String", "DOWNLOAD_PAGE_URL", "\"$resolvedDownloadPageUrl\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    val envFileAdmobAppId = rootProject.file(".env").takeIf { it.exists() }
      ?.readLines()
      ?.firstOrNull { it.trim().startsWith("ADMOB_APP_ID=") }
      ?.substringAfter("=")
      ?.trim()
      ?.trim('"', '\'')
      ?.takeIf { it.isNotBlank() }
    manifestPlaceholders["ADMOB_APP_ID"] =
      System.getenv("ADMOB_APP_ID")?.takeIf { it.isNotBlank() }
        ?: envFileAdmobAppId
        ?: "ca-app-pub-3940256099942544~3347511713"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // Unused Firebase BOM & AI/AppCheck dependencies commented out to shrink APK size:
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.service)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.androidx.media3.exoplayer)
  implementation(libs.androidx.media3.session)
  implementation(libs.androidx.media3.ui)
  implementation(libs.androidx.media3.common)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.play.services.ads)
  implementation(libs.retrofit)
  implementation(libs.zxing.core)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
