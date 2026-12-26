plugins {
  alias(libs.plugins.kotlinJvm)
  alias(libs.plugins.testballoon)
}

kotlin { jvmToolchain(21) }

dependencies {
  implementation(platform(libs.compose.ai.tools.bom))
  implementation(platform(libs.compose.ui.builder.bom))
  implementation(libs.compose.ui.builder.runtime)
  testImplementation(kotlin("test"))
  testImplementation(libs.testballoon.framework.core)
}

val catalogDirectory = project(":ui-builder-catalog").layout.buildDirectory.dir("catalog")

tasks.named<Test>("test") {
  dependsOn(":ui-builder-catalog:exportTypedCatalog")
  inputs.dir(catalogDirectory)
  systemProperty("typedCatalogDirectory", catalogDirectory.get().asFile.absolutePath)
  systemProperty("wasmSupported", "true")
}
