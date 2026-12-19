plugins {
  alias(libs.plugins.androidTest)
  alias(libs.plugins.androidxBaselineProfile)
}

kotlin { jvmToolchain(21) }

android {
  namespace = "ee.schimke.meshcore.baseline.wear"
  compileSdk {
    version = release(libs.versions.android.compileSdk.get().toInt()) { minorApiLevel = 2 }
  }
  defaultConfig {
    minSdk = libs.versions.android.minSdk.get().toInt()
    targetSdk = libs.versions.android.targetSdk.get().toInt()
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }
  targetProjectPath = ":wear"
}

dependencies {
  implementation(libs.androidx.benchmark.macro.junit4)
  implementation(libs.androidx.testExt.junit)
  implementation(libs.androidx.runner)
}
