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

  implementation(libs.okhttp)
  implementation(libs.okhttp.core)
  implementation(libs.serialization.json)

  testImplementation(libs.bundles.testing.jvm)
  testImplementation(libs.okhttp.mockwebserver)
}
