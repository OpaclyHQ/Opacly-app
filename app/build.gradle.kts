import com.android.build.api.variant.BuildConfigField

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

val fossOnly = providers.gradleProperty("fossOnly").isPresent ||
  (gradle.startParameter.taskNames.isNotEmpty() && gradle.startParameter.taskNames.all { it.contains("foss", ignoreCase = true) })

if (!fossOnly) {
  apply(plugin = "com.mappls.services.android")
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
}

fun File.hasMapplsConfig() = listFiles()?.any { it.isFile && it.name.endsWith(".a.olf") } == true
val commonMappls = projectDir.hasMapplsConfig()
val releaseMappls = commonMappls || file("src/release").hasMapplsConfig()
val debugMappls = commonMappls || file("src/debug").hasMapplsConfig()

android {
  namespace = "io.opacly.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "io.opacly.app"
    minSdk = 24
    targetSdk = 36
    versionCode = 18
    versionName = "1.10.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  val fullSentryDsn = (System.getenv("SENTRY_DSN") ?: "").trim()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

  flavorDimensions += "distribution"
  productFlavors {
    create("full") {
      dimension = "distribution"
      buildConfigField("boolean", "MAPPLS_CONFIGURED", commonMappls.toString())
      buildConfigField("String", "SENTRY_DSN", "\"$fullSentryDsn\"")
    }
    create("foss") {
      dimension = "distribution"
      buildConfigField("boolean", "MAPPLS_CONFIGURED", "false")
      buildConfigField("String", "SENTRY_DSN", "\"\"")
    }
  }

  splits {
    abi {
      isEnable = true
      reset()
      include("armeabi-v7a", "arm64-v8a", "x86_64")
      isUniversalApk = true
    }
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_FILE") ?: System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("KEYSTORE_PASSWORD") ?: System.getenv("STORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS") ?: "upload"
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

      val keystorePath = System.getenv("KEYSTORE_FILE") ?: System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      val keystoreFile = file(keystorePath)
      val hasReleaseKeystore = keystoreFile.exists() && !System.getenv("KEYSTORE_PASSWORD").isNullOrBlank()
      val allowDebugSigning = System.getenv("ALLOW_DEBUG_SIGNING_FOR_RELEASE") == "true"
      if (hasReleaseKeystore) {
        signingConfig = signingConfigs.getByName("release")
      } else if (allowDebugSigning) {
        signingConfig = signingConfigs.getByName("debugConfig")
      }
    }
    create("staging") {
      initWith(getByName("release"))
      matchingFallbacks += listOf("release", "debug")
      applicationIdSuffix = ".staging"
      versionNameSuffix = "-staging"
      isDebuggable = true
      isMinifyEnabled = false
      isShrinkResources = false
      resValue("string", "app_name", "OPACLY Staging")
      val stagingUrl = System.getenv("STAGING_BACKEND_BASE_URL") ?: "https://staging.opacly.vercel.app/"
      buildConfigField("String", "BACKEND_BASE_URL", "\"$stagingUrl\"")
      signingConfig = signingConfigs.getByName("debugConfig")
    }
    debug {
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
    resValues = true
  }
  dependenciesInfo {
    // Strip Google Play's proprietary dependency metadata block for F-Droid / IzzyOnDroid compatibility.
    includeInApk = false
    includeInBundle = false
  }
  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

androidComponents {
  onVariants(selector().withFlavor("distribution" to "full")) { variant ->
    val enabled = if (variant.buildType == "debug") debugMappls else releaseMappls
    variant.buildConfigFields?.put(
      "MAPPLS_CONFIGURED",
      BuildConfigField("boolean", enabled.toString(), "Whether Mappls config blob is present")
    )
  }
}

// Only public client configuration belongs in BuildConfig and manifest placeholders.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("^(?!BACKEND_BASE_URL$).*")
}

// Exercise the actual release fields in JVM CI without building or signing an APK.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
  val releaseTaskName = if (name.contains("Foss", ignoreCase = true)) {
    "generateFossReleaseBuildConfig"
  } else {
    "generateFullReleaseBuildConfig"
  }
  val releaseConfig = tasks.named(releaseTaskName)
  inputs.files(releaseConfig, rootProject.file(".env.example"))
  systemProperty("opacly.releaseConfig", releaseConfig.get().outputs.files.asPath)
  systemProperty("opacly.excludedKeys", secrets.ignoreList.joinToString("|") { "(?:$it)" })
  systemProperty("opacly.moduleDir", projectDir)
}

tasks.matching { it.name.contains("MapplsServices") }.configureEach {
  enabled = when {
    name.contains("Foss", ignoreCase = true) -> false
    name.contains("Debug", ignoreCase = true) -> debugMappls
    else -> releaseMappls
  }
}

// Serialize Room schema export across full and foss KSP tasks to avoid racing on the shared JSON file.
tasks.matching { it.name == "kspFossDebugKotlin" }.configureEach {
  mustRunAfter(tasks.matching { it.name == "kspFullDebugKotlin" })
}
tasks.matching { it.name == "kspFossReleaseKotlin" }.configureEach {
  mustRunAfter(tasks.matching { it.name == "kspFullReleaseKotlin" })
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  if (!fossOnly) {
    "fullImplementation"(platform("com.mappls.sdk:mappls-bom:2.0.3"))
    "fullImplementation"("com.mappls.sdk:mappls-android-sdk")
    "fullImplementation"(libs.play.services.location)
    "fullImplementation"(libs.sentry.android)
  }
  implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.biometric)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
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
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.conscrypt.android)
  implementation(libs.converter.moshi)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.retrofit)
  implementation(libs.zxing.core)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.conscrypt.openjdk.uber)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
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

// Local JVM/Robolectric unit tests must use conscrypt-openjdk-uber desktop native binaries
// rather than conscrypt-android ARM/x86 Android .so libraries.
configurations.matching {
  it.name.endsWith("UnitTestCompileClasspath") || it.name.endsWith("UnitTestRuntimeClasspath")
}.configureEach {
  exclude(group = "org.conscrypt", module = "conscrypt-android")
}
