plugins {
  id("voice.library")
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.metro)
}

kotlin {
  explicitApi()
}

dependencies {
  implementation(projects.core.common)
  implementation(projects.core.data.api)
  implementation(projects.core.logging.api)
  implementation(projects.core.data.impl)
  implementation(projects.core.scanner)
  implementation(projects.core.strings)

  implementation(libs.okhttp)
  implementation(libs.okhttp.core)
  implementation(libs.serialization.json)
  implementation(libs.work.runtime)
  implementation(libs.androidxCore)

  testImplementation(libs.bundles.testing.jvm)
  testImplementation(libs.okhttp.mockwebserver)
  testImplementation(libs.work.testing)
}
