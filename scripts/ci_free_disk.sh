#!/usr/bin/env bash
# Frees disk space on GitHub-hosted Ubuntu runners before Android/Gradle builds.
set -euo pipefail

if [[ "${CI:-}" != "true" && -z "${GITHUB_ACTIONS:-}" ]]; then
  echo "Refusing to prune system directories outside CI." >&2
  exit 1
fi

echo "=== Disk usage BEFORE cleanup ==="
df -h /

remove_if_exists() {
  local path=$1
  if [[ -e "$path" ]]; then
    sudo rm -rf "$path" || true
  fi
}

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
keep_emulator="${KEEP_ANDROID_EMULATOR:-false}"

# Unused Android SDK packages (Aedo has no native NDK/CMake code).
remove_if_exists "$sdk_root/ndk"
remove_if_exists "$sdk_root/ndk-bundle"
remove_if_exists "$sdk_root/cmake"
remove_if_exists "$sdk_root/system-images"
if [[ "$keep_emulator" != "true" ]]; then
  remove_if_exists "$sdk_root/emulator"
fi

# Keep only Android platforms needed by this repo (35 Robolectric, 36 targetSdk, 37 compileSdk,
# plus 33 when running instrumentation).
if [[ -d "$sdk_root/platforms" ]]; then
  for dir in "$sdk_root"/platforms/android-*; do
    [[ -d "$dir" ]] || continue
    api="${dir##*android-}"
    case "$api" in
      35|36|37|38|39) ;;
      33)
        if [[ "$keep_emulator" != "true" ]]; then
          remove_if_exists "$dir"
        fi
        ;;
      *)
        remove_if_exists "$dir"
        ;;
    esac
  done
fi

# Keep recent build-tools (35+, release workflow uses 36.0.0, AGP 9.2 uses 36/37).
if [[ -d "$sdk_root/build-tools" ]]; then
  for dir in "$sdk_root"/build-tools/*; do
    [[ -d "$dir" ]] || continue
    ver="$(basename "$dir")"
    case "$ver" in
      35.*|36.*|37.*|38.*|39.*) ;;
      *)
        remove_if_exists "$dir"
        ;;
    esac
  done
fi

# Large unrelated toolchains preinstalled on GitHub Ubuntu images.
for path in \
  /usr/share/dotnet \
  /opt/ghc \
  /usr/local/.ghcup \
  /usr/local/share/boost \
  /opt/hostedtoolcache/CodeQL \
  /usr/share/swift \
  /usr/share/miniconda \
  /usr/local/share/powershell \
  /opt/az \
  /opt/google/chrome \
  /opt/microsoft \
  /usr/local/share/chromium; do
  remove_if_exists "$path"
done

# Prune apt package archives and unused Docker images if present.
sudo apt-get clean || true
if command -v docker >/dev/null 2>&1; then
  docker system prune -af --volumes >/dev/null 2>&1 || true
fi

echo "=== Disk usage AFTER cleanup ==="
df -h /
