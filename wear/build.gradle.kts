plugins {
  alias(libs.plugins.androidApplication)
  alias(libs.plugins.composeMultiplatform)
  alias(libs.plugins.composeCompiler)
  alias(libs.plugins.kotlinSerialization)
  alias(libs.plugins.metro)
  alias(libs.plugins.aboutlibraries)
  alias(libs.plugins.composePreview)
  alias(libs.plugins.tapmoc)
  alias(libs.plugins.androidxBaselineProfile)
  alias(libs.plugins.testballoon)
}

kotlin { jvmToolchain(21) }

composePreview {
  // Same reason :app sets this. The activity preview launches the real
  // WearMainActivity, which is constructor-injected via MetroAppComponentFactory
  // from MeshcoreWearApp — so previews must run with the manifest-declared
  // MeshcoreWearApp, not Robolectric's default stub.
  useConsumerApplication.set(true)
}

tapmoc {
  java(21)
  kotlin(libs.versions.kotlin.get())
}

android {
  namespace = "ee.schimke.meshcore.wear"
  compileSdk {
    version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 2 }
  }
  defaultConfig {
    // The phone's applicationId: the Wearable Data Layer only delivers messages (the watch's
    // gRPC channel to MeshcoreWearDataService) between apps with the same package and signing
    // key on each node, so a different id leaves the watch "Phone not reachable".
    applicationId = "ee.schimke.meshed"
    minSdk = libs.versions.android.minSdk.get().toInt()
    targetSdk = libs.versions.android.targetSdk.get().toInt()
    versionCode = 1
    versionName = "0.1"
  }
  // Signed with the phone's key, for the same reason.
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
  baselineProfile(project(":wearBaselineProfile"))
  implementation(libs.androidx.profileinstaller)
  // gRPC proto stubs — the watch is a pure gRPC consumer
  implementation(projects.meshcoreGrpcService)

  // Horologist: gRPC transport over Wearable Data Layer (NOT Compose)
  implementation(libs.horologist.datalayer.grpc)
  implementation(libs.horologist.datalayer.watch)
  implementation(libs.playservices.wearable)

  // Wear Compose Material 3 (direct, no Horologist UI)
  implementation(libs.wear.compose.material3)
  implementation(libs.wear.compose.foundation)
  implementation(libs.wear.compose.navigation3)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.navigation3.ui)

  // Remote Compose (for widget, same libraries as phone widget)
  implementation(libs.androidx.remote.core)
  implementation(libs.androidx.remote.creation)
  implementation(libs.androidx.remote.creation.compose)
  implementation(libs.androidx.remote.tooling.preview)
  implementation(platform(libs.rc.players.bom))
  implementation(libs.rc.widget.wear)
  // Wear Remote Compose Material 3 components
  implementation(libs.wear.compose.remote.material3)

  // Standard Compose + lifecycle
  implementation(libs.compose.runtime)
  implementation(platform(libs.compose.preview.daemon.bom))
  implementation(libs.compose.preview.annotations)
  implementation(libs.compose.ui)
  implementation(libs.compose.uiToolingPreview)
  implementation(libs.compose.material.icons.extended)
  implementation(libs.compose.ui.text.google.fonts)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtimeCompose)
  implementation(libs.androidx.lifecycle.viewmodelCompose)
  implementation(libs.metrox.android)
  implementation(libs.metrox.viewmodel)
  implementation(libs.metrox.viewmodel.compose)
  implementation(libs.aboutlibraries.compose.wear.m3)
  implementation(libs.kotlinx.coroutines.android)

  implementation(libs.wear.compose.ui.tooling)
  // Keep Remote Compose widget previews recorder-aware and safe under catalog theme overrides.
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
