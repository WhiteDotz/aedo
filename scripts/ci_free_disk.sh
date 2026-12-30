#!/usr/bin/env bash
# Frees disk space on GitHub-hosted Ubuntu runners before Android/Gradle builds.
set -euo pipefail

remove_if_exists() {
  local path=$1
  if [[ ! -e "$path" && ! -L "$path" ]]; then
    return 0
  fi
  if [[ -w "$path" || -w "$(dirname "$path")" ]]; then
    if rm -rf "$path" 2>/dev/null; then
      return 0
    fi
  fi
  sudo rm -rf "$path" || true
}

cleanup_system_images() {
  local sdk_root=$1
  local keep_emulator=$2
  if [[ "$keep_emulator" != "true" ]]; then
    remove_if_exists "$sdk_root/system-images"
    return 0
  fi
  [[ -d "$sdk_root/system-images" ]] || return 0
  local image
  for image in "$sdk_root"/system-images/*; do
    [[ -e "$image" || -L "$image" ]] || continue
    if [[ "$(basename "$image")" == "android-33" ]]; then
      echo "Keeping system image $image (required by API 33 managed device)"
    else
      echo "Removing system image $image"
      remove_if_exists "$image"
    fi
  done
}

cleanup_sdk() {
  local sdk_root=$1
  local keep_emulator=$2

  # Unused Android SDK packages (Aedo has no native NDK/CMake code).
  remove_if_exists "$sdk_root/ndk"
  remove_if_exists "$sdk_root/ndk-bundle"
  remove_if_exists "$sdk_root/cmake"
  cleanup_system_images "$sdk_root" "$keep_emulator"
  if [[ "$keep_emulator" != "true" ]]; then
    remove_if_exists "$sdk_root/emulator"
  elif [[ -d "$sdk_root/emulator" ]]; then
    echo "Keeping $sdk_root/emulator (required by API 33 managed device)"
  fi

  # Keep only Android platforms needed by this repo (35 Robolectric, 36 targetSdk, 37 compileSdk,
  # plus 33 when running instrumentation).
  if [[ -d "$sdk_root/platforms" ]]; then
    local dir api
    for dir in "$sdk_root"/platforms/android-*; do
      [[ -d "$dir" ]] || continue
      api="${dir##*android-}"
      case "$api" in
        35|36|37|38|39) ;;
        33)
          if [[ "$keep_emulator" != "true" ]]; then
            remove_if_exists "$dir"
          else
            echo "Keeping platform $dir (required by API 33 managed device)"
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
    local dir ver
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
}

cleanup_unrelated_toolchains() {
  # Large unrelated toolchains preinstalled on GitHub Ubuntu images.
  local path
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
}

main() {
  if [[ "${CI:-}" != "true" && -z "${GITHUB_ACTIONS:-}" ]]; then
    echo "Refusing to prune system directories outside CI." >&2
    exit 1
  fi

  local sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
  local keep_emulator="${KEEP_ANDROID_EMULATOR:-false}"

  echo "=== Disk usage BEFORE cleanup ==="
  df -h /

  cleanup_sdk "$sdk_root" "$keep_emulator"
  cleanup_unrelated_toolchains

  # Prune apt package archives and unused Docker images if present.
  sudo apt-get clean || true
  if command -v docker >/dev/null 2>&1; then
    docker system prune -af --volumes >/dev/null 2>&1 || true
  fi

  echo "=== Disk usage AFTER cleanup ==="
  df -h /
}

if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
  main "$@"
fi
