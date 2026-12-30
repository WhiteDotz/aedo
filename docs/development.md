# Development

## Project Setup

To run the project, open it in the latest version of Android Studio and build as usual.
Aedo requires **JDK 21**; the Gradle toolchain resolves it automatically via the Foojay convention
(`gradle/gradle-daemon-jvm.properties` also pins the daemon to Azul JDK 21, matching CI).

The default development variant is `libreDebug`. It needs no Google services or credentials — Aedo has no Firebase,
analytics, or remote config. Release builds use the `libre` flavor.

By default, there is not enough memory configured for Gradle. You can fix this by running:

```sh
scripts/gradle_bootstrap.sh
```

This configures your global `~/.gradle/gradle.properties` to use more memory, depending on your machine.
Check the `gradle_bootstrap.sh` script for exact details.

## Tests

### Unit tests

To run the unit tests, run the following command:

```sh
./gradlew voiceUnitTest
```

For the fast critical safety net, run `./gradlew criticalTest`. See [TESTING.md](../TESTING.md) for
the module list and the CI/instrumentation lanes.

Run `clean` separately from tests; use `--no-configuration-cache` on the following
test command to recreate the generated Robolectric SDK configuration.

### Instrumentation tests

To run the instrumentation tests locally, run the following command:

```sh
./gradlew voiceDeviceLibreDebugAndroidTest \
  -Pandroid.testoptions.manageddevices.emulator.gpu=host \
  -Pandroid.testInstrumentationRunnerArguments.class=voice.app.AppLaunchSmokeTest,voice.app.SleepTimerIntegrationTest,voice.app.FeatureRegressionTest,voice.app.AndroidAutoMediaButtonTest
```

Gradle managed devices run headless (`-no-window` equivalent). Use `-gpu host`; never
`swiftshader_indirect`. Instrumentation is manual (`workflow_dispatch`) in CI; see
[TESTING.md](../TESTING.md).

## Ktlint

Aedo uses **Ktlint** to enforce consistent code formatting.

- Check for formatting issues:

```sh
./gradlew lintKotlin
```

- Auto-fix formatting:

```sh
./gradlew formatKotlin
```

- To make commits fail on formatting errors, set up a pre-commit hook:

```sh
echo "./gradlew lintKotlin" > .git/hooks/pre-commit
chmod +x .git/hooks/pre-commit
```

## Dependency updates

Run Renovate locally from the repository root:

```sh
./scripts/renovate_local.sh
```

The script uses pinned Renovate and Node versions, validates `renovate.json`, and
runs Renovate's local lookup-only mode for Gradle dependencies. Local mode does
not edit files or create branches. Apply reviewed updates in small batches, then
run the unit, lint, build, and relevant emulator tests before committing them.

## Releasing

Before tagging, refresh the README, F-Droid description and version-code changelog.
Follow [the screenshot checklist](screenshots/README.md): retain the published image
filenames, export current captures, and run `python3 docs/screenshots/validate.py`.
CI checks dimensions, slot coverage, matching captioned frames, stale exports and
duplicate decoded pixels in both source captures and final images.
Deleting or renaming a published image can leave an old screenshot on F-Droid.

Follow the [release checklist](release-checklist.md) before merging or tagging.
Pushing a tag `v<versionName>` starts the
[Release Workflow](https://github.com/WhiteDotz/aedo/actions/workflows/release.yml).
Manual runs must also use that version's matching tag.

The workflow verifies release metadata before building: `versionName` and `versionCode` must be
literal values in `app/build.gradle.kts`, the tag must equal `v<versionName>`, the changelog at
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` must exist and be at most 500
characters, and `versionCode` must exceed earlier Aedo release tags when tag history is available.
`scripts/release.main.kts --check` runs the same metadata checks locally; without `--check` it
creates and pushes the tag after confirmation.

The workflow builds a signed `libre` release APK, independently rebuilds it with
F-Droid's prebuild adjustments, and checks reproducibility by copying and verifying
the APK signature. A mismatch stops the release before draft creation.
It then publishes a draft GitHub release. F-Droid picks up the binary
from the published release later; the draft must first be published. Verify the
live F-Droid screenshot listing after its metadata refresh. Local validation is
not evidence that the public listing has already changed.

CI signs the release APK from base64-encoded keystore secrets. The release requires these secrets:

| Secret              | Purpose                                  |
|---------------------|------------------------------------------|
| `KEYSTORE_BASE64`   | Release keystore, base64 encoded.        |
| `KEYSTORE_PASSWORD` | Release keystore password.               |
| `KEY_ALIAS`         | Release key alias.                       |
| `KEY_PASSWORD`      | Release key password.                    |

### CI debug APK keystore

`ci.yml` optionally decodes the repository secret `AEDO_DEBUG_KEYSTORE_BASE64` to
`~/.android/debug.keystore` (password `android`, alias `androiddebugkey`, JKS) so cloud debug APKs
keep a stable signature and can update in place. It is independent of the release secrets and is
never committed. To create and upload a dedicated CI debug keystore locally:

```sh
keytool -genkeypair -keystore aedo-debug.jks -storetype JKS \
  -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Aedo CI Debug,O=Aedo,C=US"
base64 -w0 aedo-debug.jks > aedo-debug.jks.b64
gh secret set AEDO_DEBUG_KEYSTORE_BASE64 < aedo-debug.jks.b64
rm -f aedo-debug.jks aedo-debug.jks.b64
```

Without the secret, `ci.yml` still builds but logs a notice; the debug APK uses an ephemeral
keystore and cannot update an existing installation in place.

## Versioning

Aedo uses literal semantic `MAJOR.MINOR.PATCH` `versionName` values and a monotonic integer
`versionCode` (currently `0.1.0` / `1`) in [`app/build.gradle.kts`](../app/build.gradle.kts).
Each release is tagged `v<versionName>` (for example `v0.1.0`) and needs release notes at
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (F-Droid limit: 500 characters).
Bump both literals before a release; keep `versionCode` greater than every published or tester
build. `scripts/release.main.kts` reads those literals instead of computing a date-based version.
