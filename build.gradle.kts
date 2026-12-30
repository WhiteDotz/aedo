plugins {
  alias(libs.plugins.compose.compiler) apply false
  id("voice.ktlint")
}

tasks.wrapper {
  distributionType = Wrapper.DistributionType.ALL
}

tasks.register("criticalTest") {
  group = "verification"
  description = "Runs the fast unit-test safety net for playback, sleep timer, persistence, remote, scanner, bookmarks, and settings."
  dependsOn(
    ":app:testLibreDebugUnitTest",
    ":core:data:api:testDebugUnitTest",
    ":core:data:impl:testDebugUnitTest",
    ":core:playback:testDebugUnitTest",
    ":core:remote:testDebugUnitTest",
    ":core:scanner:testDebugUnitTest",
    ":core:sleepTimer:impl:testDebugUnitTest",
    ":features:bookmark:testDebugUnitTest",
    ":features:playbackScreen:testDebugUnitTest",
    ":features:settings:testDebugUnitTest",
    ":features:sleepTimer:testDebugUnitTest",
  )
}
