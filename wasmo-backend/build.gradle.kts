@file:OptIn(ExperimentalWasmDsl::class)

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
  alias(libs.plugins.kotlinMultiplatform)
  alias(libs.plugins.ktfmt)
}

ktfmt { googleStyle() }

tasks.withType<Test>().configureEach { useJUnitPlatform() }

kotlin {
  jvm()
  // Nothing runs this yet. It keeps the code free of Java, for when Wasmo runs apps' `app.wasm`.
  wasmWasi { nodejs() }

  sourceSets {
    commonMain.dependencies {
      implementation("wasmo:platform-api")
      implementation("wasmo:wasmox-sql")
      implementation(wasmo.brevity)
      implementation(wasmo.kotlinx.serialization.json)
      implementation(wasmo.okio)
    }
    jvmTest.dependencies {
      implementation("wasmo:platform-testing")
      implementation(libs.kotlin.test)
      implementation(wasmo.kotlinx.coroutines.test)
    }
  }
}
