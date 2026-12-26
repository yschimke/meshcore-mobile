plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.testballoon)
}

kotlin {
  jvmToolchain(21)
  jvm()
  @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class) wasmJs { browser() }
  sourceSets {
    commonMain.dependencies {
      api(projects.meshcoreCore)
      implementation(libs.kotlinx.coroutines.core)
    }
    commonTest.dependencies {
      implementation(libs.kotlin.test)
      implementation(libs.testballoon.framework.core)
      implementation(libs.kotlinx.coroutines.test)
    }
  }
}
