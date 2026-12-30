# Testing Aedo

Use the smallest lane that matches the change. Emulator and uninstall/restore checks are not part of the normal edit loop.

## During development

Run the changed module, for example:

```bash
./gradlew :core:playback:testDebugUnitTest
./gradlew :core:data:impl:testDebugUnitTest
./gradlew :core:scanner:testDebugUnitTest
```

Before pushing a change that can affect a core user journey, run:

```bash
./gradlew criticalTest
```

`criticalTest` is a fast JVM unit-test suite; it does not run instrumentation. It covers:

- `:app:testLibreDebugUnitTest` — including `BackupRulesTest` and navigation/time helpers.
- `:core:data:api:testDebugUnitTest` — including `SleepTimerChainTest`.
- `:core:data:impl:testDebugUnitTest` — persistence, migrations, and backup compatibility.
- `:core:playback:testDebugUnitTest`
- `:core:remote:testDebugUnitTest` — WebDAV, direct URL import, covers, downloads.
- `:core:scanner:testDebugUnitTest`
- `:core:sleepTimer:impl:testDebugUnitTest`
- `:features:bookmark:testDebugUnitTest`
- `:features:playbackScreen:testDebugUnitTest`
- `:features:settings:testDebugUnitTest`
- `:features:sleepTimer:testDebugUnitTest`

The full JVM suite remains `./gradlew voiceUnitTest` (all modules, not instrumentation). Aim to keep `criticalTest` under a couple of minutes warm.

## Pull requests (`ci.yml`)

`.github/workflows/ci.yml` runs these jobs in parallel on pushes to `main` and pull requests:

- `screenshots` — Python screenshot-slot tests and `docs/screenshots/validate.py`.
- `lint` — `./gradlew :app:lintLibreDebug`, uploading the lint report.
- `unit` — tests `scripts/ci_free_disk.sh` with `scripts/test-ci-free-disk.sh`, then runs
  `./gradlew voiceUnitTest lintKotlin :app:assembleLibreDebug`, publishes JUnit results, and uploads the
  `aedo-libre-debug-apk` artifact with a `build-metadata.txt` (commit, run, version, signing mode).

CI does **not** run instrumentation. There is no nightly workflow.

The CI debug APK gets `voice.debugVersionName=0.1.0-debug-<run>-<sha7>` and
`voice.debugVersionCode=<run>`, so consecutive runs update in place when signed with the same key.
If the repository secret `AEDO_DEBUG_KEYSTORE_BASE64` is configured (base64 of a JKS with alias
`androiddebugkey` and store/key password `android`), `build_setup` writes it to
`~/.android/debug.keystore` with mode 600 and `app/build.gradle.kts` signs debug builds with it.
Without the secret, the job logs a notice and falls back to an ephemeral debug keystore, so the
APK will not update an existing install in place.

## Instrumentation (manual dispatch)

`.github/workflows/instrumentation.yml` is `workflow_dispatch` only. It runs one Gradle managed
device: `voiceDevice` (Pixel 9, **API 33 only**). GitHub-hosted Ubuntu runners provide only about
7 GB RAM and ~14 GB free disk before cleanup, so the cloud emulator is best-effort; failures upload
`instrumentation-reports` and runner diagnostics, and the workflow summary states the outcome.

To reproduce the device lane locally:

```bash
./gradlew :app:voiceDeviceLibreDebugAndroidTest \
  -Pandroid.testoptions.manageddevices.emulator.gpu=host \
  -Pandroid.testInstrumentationRunnerArguments.class=voice.app.AppLaunchSmokeTest,voice.app.SleepTimerIntegrationTest,voice.app.FeatureRegressionTest,voice.app.AndroidAutoMediaButtonTest
```

Gradle managed devices start the emulator headless, equivalent to `-no-window`. Use `-gpu host`;
never use `swiftshader_indirect`, which segfaults qemu on this app. For a directly managed local
emulator, the documented flags are `-gpu host -no-window` (do not pass `-no-audio`).

The command runs only `AppLaunchSmokeTest`, `SleepTimerIntegrationTest`, `FeatureRegressionTest`,
and `AndroidAutoMediaButtonTest`. A new critical instrumentation class is not covered until its
class name is added to both `.github/workflows/instrumentation.yml` and this command.

The workflow passes `keep-android-emulator=true`; `scripts/ci_free_disk.sh` then preserves
`platforms/android-33`, `emulator/`, and `system-images/android-33/` while deleting other system
images. `scripts/test-ci-free-disk.sh` verifies that logic. The first local run may download an
Android system image; warm runs should complete in roughly one minute.

## Persistence compatibility rule

Files under `core/data/impl/src/test/resources/backups/` are immutable released-format inputs. Tests must read these bytes directly; they must not recreate an old backup with the current serializer.

Any change to a persisted DTO, Room schema, backup envelope, checksum, or restored setting must include:

1. A fixture representing the previous readable format.
2. Assertions for the user data affected by the change.
3. A mutation check showing the test fails when the compatibility behavior is removed.

Fixtures must contain synthetic or anonymised data only.

## Release checks

There is no nightly workflow. Before publishing a release candidate:

1. Install it over a populated previous release and verify books, progress, settings, statistics, covers, and bookmarks.
2. Restore a previous-format external backup into an empty debug installation.
3. Run `scripts/test-backup-restore.sh` on a dedicated test device or emulator. It defaults to
   `mx.whitedot.aedo.debug`, requires an installed package and connected adb device, backs up via
   the local transport, then uninstalls and reinstalls the same APKs. It intentionally uninstalls
   the selected package; launch the app afterwards and verify the restored data by hand.
4. On a physical device, play, pause, seek, use Previous and Next from the app and lockscreen, and verify chapter names and progress.
5. Leave the release as a draft until the physical-device check passes.

Release metadata is gated by `.github/workflows/release.yml`: tag `v<versionName>`, a matching
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (<=500 chars), and a versionCode
greater than earlier Aedo release tags when history is available.

## Regression rule

For every reported bug: reproduce it, add a test that fails for the same reason, demonstrate the failure, restore/fix production code, then run `criticalTest`. A test that still passes with the bug deliberately reintroduced does not protect the behavior.
