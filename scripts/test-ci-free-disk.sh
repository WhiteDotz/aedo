#!/usr/bin/env bash
# Unit tests for the SDK/image cleanup logic in scripts/ci_free_disk.sh.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=ci_free_disk.sh
source "$script_dir/ci_free_disk.sh"

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

assert_dir() {
  [[ -d "$1" ]] || fail "expected directory to exist: $1"
}

assert_missing() {
  [[ ! -e "$1" && ! -L "$1" ]] || fail "expected path to be removed: $1"
}

make_sdk_fixture() {
  local sdk=$1
  mkdir -p \
    "$sdk/system-images/android-33/google_apis/x86_64" \
    "$sdk/system-images/android-34/google_apis/x86_64" \
    "$sdk/system-images/android-35/google_apis/x86_64" \
    "$sdk/emulator" \
    "$sdk/ndk/29.0.0" \
    "$sdk/ndk-bundle" \
    "$sdk/cmake/3.22.1" \
    "$sdk/platforms/android-33" \
    "$sdk/platforms/android-34" \
    "$sdk/platforms/android-35" \
    "$sdk/platforms/android-36" \
    "$sdk/platforms/android-37" \
    "$sdk/build-tools/34.0.0" \
    "$sdk/build-tools/35.0.0" \
    "$sdk/build-tools/36.0.0"
}

tmp_root=$(mktemp -d)
trap 'rm -rf "$tmp_root"' EXIT

# keep-android-emulator=true preserves the API 33 emulator stack and deletes other images.
keep_sdk="$tmp_root/sdk-keep"
make_sdk_fixture "$keep_sdk"
cleanup_sdk "$keep_sdk" "true"

assert_dir "$keep_sdk/system-images/android-33/google_apis/x86_64"
assert_dir "$keep_sdk/emulator"
assert_dir "$keep_sdk/platforms/android-33"
assert_dir "$keep_sdk/platforms/android-35"
assert_dir "$keep_sdk/platforms/android-36"
assert_dir "$keep_sdk/platforms/android-37"
assert_dir "$keep_sdk/build-tools/35.0.0"
assert_dir "$keep_sdk/build-tools/36.0.0"

assert_missing "$keep_sdk/system-images/android-34"
assert_missing "$keep_sdk/system-images/android-35"
assert_missing "$keep_sdk/ndk"
assert_missing "$keep_sdk/ndk-bundle"
assert_missing "$keep_sdk/cmake"
assert_missing "$keep_sdk/platforms/android-34"
assert_missing "$keep_sdk/build-tools/34.0.0"

# Default (keep-android-emulator=false) still removes the emulator and all system images.
drop_sdk="$tmp_root/sdk-drop"
make_sdk_fixture "$drop_sdk"
cleanup_sdk "$drop_sdk" "false"

assert_missing "$drop_sdk/system-images"
assert_missing "$drop_sdk/emulator"
assert_missing "$drop_sdk/platforms/android-33"
assert_missing "$drop_sdk/platforms/android-34"
assert_missing "$drop_sdk/ndk"
assert_missing "$drop_sdk/cmake"
assert_missing "$drop_sdk/build-tools/34.0.0"
assert_dir "$drop_sdk/platforms/android-35"
assert_dir "$drop_sdk/platforms/android-36"
assert_dir "$drop_sdk/platforms/android-37"
assert_dir "$drop_sdk/build-tools/36.0.0"

# Missing SDK directories are a no-op.
cleanup_sdk "$tmp_root/does-not-exist" "true"

echo "ci_free_disk.sh tests passed"
