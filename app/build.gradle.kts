import com.github.triplet.gradle.androidpublisher.ReleaseStatus

val appVersionName = "0.1.17" // x-release-please-version

// Pack MAJOR.MINOR.PATCH into a monotonic int. Caps at major < 22.
val appVersionCode: Int = run {
  val parts = appVersionName.split(".", "-").mapNotNull { it.toIntOrNull() }
  val major = parts.getOrNull(0) ?: 0
  val minor = parts.getOrNull(1) ?: 0
  val patch = parts.getOrNull(2) ?: 0
  major * 10_000 + minor * 100 + patch
}
  .coerceAtLeast(1)

plugins {
  // AGP 9 has built-in Kotlin support, so `com.android.application`
  // alone covers both Android and Kotlin compilation — don't add
  // `org.jetbrains.kotlin.android` on top (it's rejected as redundant).
  alias(libs.plugins.androidApplication)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.ksp)
  alias(libs.plugins.metro)
  alias(libs.plugins.kotlinSerialization)
  alias(libs.plugins.playPublisher)
  alias(libs.plugins.tapmoc)
  alias(libs.plugins.composePreview)
  alias(libs.plugins.androidxBaselineProfile)
  alias(libs.plugins.testballoon)
}

// Configuration is injected before Gradle starts in release CI. Firebase's
// provider initializes Analytics and uncaught-crash reporting automatically.
val firebaseEnabled = file("google-services.json").isFile

if (firebaseEnabled) {
  apply(plugin = "com.google.gms.google-services")
  apply(plugin = "com.google.firebase.crashlytics")
}

play {
  track.set("internal")
  defaultToAppBundles.set(true)
  releaseStatus.set(ReleaseStatus.COMPLETED)
  // Skip API calls in CI runs that build but don't publish (e.g. PRs).
  enabled.set(System.getenv("ANDROID_PUBLISHER_CREDENTIALS") != null)
}

kotlin { jvmToolchain(21) }

composePreview {
  // Activity heroes + the getting-started app tour launch the real MainActivity,
  // which is constructor-injected via MetroAppComponentFactory from MeshcoreApp —
  // so previews must run with the manifest-declared MeshcoreApp, not Robolectric's default stub.
  useConsumerApplication.set(true)
}

tapmoc {
  java(21)
  kotlin(libs.versions.kotlin.get())
}

android {
  namespace = "ee.schimke.meshcore.app"
  compileSdk {
    version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 2 }
  }
  defaultConfig {
    applicationId = "ee.schimke.meshed"
    minSdk = libs.versions.android.minSdk.get().toInt()
    targetSdk = libs.versions.android.targetSdk.get().toInt()
    versionCode = appVersionCode
    versionName = appVersionName
  }
  val releaseKeystorePath = System.getenv("MESHCORE_KEYSTORE_PATH")
  signingConfigs {
    if (releaseKeystorePath != null) {
      create("release") {
        storeFile = file(releaseKeystorePath)
        storePassword = System.getenv("MESHCORE_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("MESHCORE_KEY_ALIAS")
        keyPassword = System.getenv("MESHCORE_KEY_PASSWORD")
      }
    }
  }
  buildTypes {
    getByName("release") {
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (releaseKeystorePath != null) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  testOptions.unitTests {
    isIncludeAndroidResources = true
  }
}

dependencies {
  baselineProfile(project(":mobileBaselineProfile"))
  implementation(libs.androidx.profileinstaller)
  if (firebaseEnabled) {
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
  }

  implementation(projects.meshcoreGrpcService)
  implementation(libs.grpc.binder)
  implementation(libs.androidx.lifecycle.service)
  implementation(libs.horologist.datalayer.grpc)
  implementation(libs.horologist.datalayer.phone)
  implementation(libs.playservices.wearable)
  implementation(projects.meshcoreCore)
  // Transport modules are reached only through meshcore-mobile / meshcore-session;
  // the app no longer depends on meshcore-transport-* directly.
  implementation(projects.meshcoreComponents)
  implementation(projects.meshcoreMobile)
  implementation(projects.meshcoreSession)
  implementation(projects.meshcoreData)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.activity.compose)
  implementation(libs.compose.runtime)
  implementation(libs.compose.foundation)
  implementation(libs.compose.material3)
  implementation(libs.compose.material.icons.extended)
  implementation(libs.compose.ui.text.google.fonts)
  implementation(libs.compose.ui)
  implementation(libs.compose.uiToolingPreview)
  // ThemeCatalog providers make every persisted palette x light/dark combination available both
  // as a generated specimen sheet and as a live theme override for any app preview.
  implementation(platform(libs.compose.preview.daemon.bom))
  implementation(libs.compose.preview.annotations)
  implementation(libs.androidx.lifecycle.runtimeCompose)
  implementation(libs.androidx.lifecycle.viewmodelCompose)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.navigation3.ui)
  // List-detail scene for large screens and foldables: Device lists beside the open conversation.
  implementation(libs.compose.adaptive)
  implementation(libs.compose.adaptive.layout)
  implementation(libs.compose.adaptive.navigation)
  implementation(libs.compose.adaptive.navigation3)
  implementation(projects.meshcoreDevicesProto)
  implementation(libs.androidx.datastore)
  implementation(libs.androidx.remote.core)
  implementation(libs.androidx.remote.creation)
  implementation(libs.androidx.remote.creation.compose)
  implementation(libs.androidx.remote.tooling.preview)
  implementation(platform(libs.rc.players.bom))
  implementation(libs.rc.widget.launcher)
  implementation(libs.androidx.work.runtime)
  implementation(libs.metrox.android)
  implementation(libs.wear.compose.remote.material3)
  implementation(libs.androidx.appfunctions)
  implementation(libs.aboutlibraries.compose.m3)
  ksp(libs.androidx.appfunctions.compiler)
  // Required in the preview runtime: substitutes RemotePreviewWrapper with the recorder-aware
  // wrapper, emits the .rc sidecar, and marks it structural so theme overrides nest around it.
  debugImplementation(libs.compose.preview.remotecompose.connector)
  // The connector's default `androidx-embedded` player; without it every RemotePreview render
  // throws RemoteComposeLinkageException (RcPlayerKt / RcPlayerState not found).
  debugImplementation(libs.compose.preview.rc.embedded.player)
  debugImplementation(libs.compose.uiTooling)
  testImplementation(libs.robolectric)
  testImplementation(libs.junit4)
  testImplementation(libs.testballoon.framework.core)
  testImplementation(libs.testballoon.robolectric)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.testExt.junit)
}
