#!/usr/bin/env kotlin
@file:DependsOn("com.github.ajalt.clikt:clikt-jvm:5.1.0")

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.core.terminal
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.mordant.terminal.YesNoPrompt
import java.io.File

/**
 * Validates the version declared in app/build.gradle.kts and tags it.
 *
 * The release scheme matches .github/workflows/release.yml:
 * - versionName and versionCode are literals in app/build.gradle.kts;
 * - release notes live at fastlane/metadata/android/en-US/changelogs/<versionCode>.txt (<=500 chars);
 * - the tag is v<versionName>, and versionCode must grow relative to earlier Aedo tags.
 */
class Release : CliktCommand() {

  private val checkOnly by option("--check", "--test", help = "Validate release metadata without creating a tag").flag()
  private val noConfirm by option("--no-confirm").flag()

  data class Metadata(val versionName: String, val versionCode: Int, val changelog: File)

  fun runCommand(vararg args: String): String {
    val process = ProcessBuilder(*args)
      .redirectErrorStream(true)
      .start()
    val output = process.inputStream.bufferedReader().readText().trim()
    val exitCode = process.waitFor()
    check(exitCode == 0) {
      buildString {
        append("Command ${args.joinToString(" ")} failed with exit $exitCode")
        if (output.isNotBlank()) {
          append('\n')
          append(output)
        }
      }
    }
    return output
  }

  fun runCommandOrNull(vararg args: String): String? {
    val process = ProcessBuilder(*args)
      .redirectErrorStream(true)
      .start()
    val output = process.inputStream.bufferedReader().readText().trim()
    return if (process.waitFor() == 0) output else null
  }

  fun readMetadata(): Metadata {
    val gradleFile = File("app/build.gradle.kts")
    check(gradleFile.isFile) { "Run this script from the repository root (missing ${gradleFile.path})" }
    val text = gradleFile.readText()
    val versionName = Regex("(?m)^\\s*versionName = \"([^\"]+)\"")
      .find(text)?.groupValues?.get(1)
      ?: error("Could not find versionName literal in app/build.gradle.kts")
    check(Regex("""^[0-9]+\.[0-9]+\.[0-9]+$""").matches(versionName)) {
      "versionName must be MAJOR.MINOR.PATCH, got '$versionName'"
    }
    val versionCode = Regex("""(?m)^\s*versionCode = ([0-9]+)""")
      .find(text)?.groupValues?.get(1)?.toIntOrNull()
      ?: error("Could not find a valid versionCode literal in app/build.gradle.kts")
    check(versionCode in 1..2_100_000_000) {
      "versionCode must be between 1 and 2100000000, got $versionCode"
    }
    val changelog = File("fastlane/metadata/android/en-US/changelogs/$versionCode.txt")
    check(changelog.isFile) { "Missing release notes: ${changelog.path}" }
    val notes = changelog.readText()
    check(notes.isNotBlank()) { "Release notes are empty: ${changelog.path}" }
    check(notes.codePointCount(0, notes.length) <= 500) {
      "Release notes exceed F-Droid's 500-character limit: ${changelog.path}"
    }
    return Metadata(versionName = versionName, versionCode = versionCode, changelog = changelog)
  }

  fun previousAedoRelease(tagToSkip: String): Pair<String, Int>? {
    val tags = runCommandOrNull("git", "tag", "--list", "v*")?.lines().orEmpty()
    var best: Pair<String, Int>? = null
    for (tag in tags) {
      if (tag.isBlank() || tag == tagToSkip) continue
      val gradle = runCommandOrNull("git", "show", "$tag:app/build.gradle.kts") ?: continue
      if (!gradle.contains("applicationId = \"mx.whitedot.aedo\"")) continue
      val code = Regex("""(?m)^\s*versionCode = ([0-9]+)""")
        .find(gradle)?.groupValues?.get(1)?.toIntOrNull() ?: continue
      if (best == null || code > best.second) {
        best = tag to code
      }
    }
    return best
  }

  fun tagInGitAndPush(tag: String) {
    runCommand("git", "tag", "-a", tag, "-m", "Release $tag")
    runCommand("git", "push", "origin", "refs/tags/$tag")
  }

  override fun run() {
    val metadata = readMetadata()
    val tag = "v${metadata.versionName}"
    val existingTag = runCommandOrNull("git", "rev-parse", "-q", "--verify", "refs/tags/$tag")
    previousAedoRelease(tag)?.let { (previousTag, previousCode) ->
      check(metadata.versionCode > previousCode) {
        "versionCode ${metadata.versionCode} must be greater than $previousCode (tag $previousTag)"
      }
      echo("Previous Aedo release: $previousTag (versionCode $previousCode)")
    }
    echo("Release metadata OK: $tag (versionCode ${metadata.versionCode}), notes ${metadata.changelog.path}")
    if (checkOnly) {
      if (existingTag != null) {
        echo("Note: tag $tag already exists locally; bump the version before creating a new release.")
      }
      return
    }
    check(existingTag == null) {
      "Tag $tag already exists; bump versionName/versionCode instead of reusing a tag."
    }

    val shouldRelease = confirmRelease(tag)
    if (!shouldRelease) {
      echo("Aborting release")
      return
    }
    if (confirmPush(tag)) {
      tagInGitAndPush(tag = tag)
    }
  }

  private fun confirmRelease(newTag: String): Boolean {
    if (noConfirm) return true
    return YesNoPrompt(
      prompt = "Release version $newTag",
      terminal = terminal,
      default = true,
    ).ask() ?: false
  }

  private fun confirmPush(tag: String): Boolean {
    if (noConfirm) return true
    return YesNoPrompt(
      prompt = "Tag $tag and push to remote",
      terminal = terminal,
      default = true,
    ).ask() ?: false
  }
}

Release().main(args)
