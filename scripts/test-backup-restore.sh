#!/usr/bin/env bash
set -euo pipefail

package_name=${1:-mx.whitedot.aedo.debug}
temp_dir=""

if ! command -v adb >/dev/null 2>&1; then
  echo "adb is not available on PATH." >&2
  exit 1
fi

if ! adb get-state >/dev/null 2>&1; then
  echo "No Android device or emulator is connected via adb." >&2
  exit 1
fi

installed_paths=$(adb shell pm path "$package_name" | tr -d '\r' || true)
if [[ "$installed_paths" != package:* ]]; then
  echo "Package $package_name is not installed; install the debug APK first." >&2
  exit 1
fi

temp_dir=$(mktemp -d)
original_transport=$(adb shell bmgr list transports | sed -n 's/^[[:space:]]*\* //p' | tr -d '\r' || true)
if [[ -z "$original_transport" ]]; then
  echo "Warning: could not determine the current backup transport; it will not be restored." >&2
fi

cleanup() {
  if [[ -n "${original_transport:-}" ]]; then
    adb shell bmgr transport "$original_transport" >/dev/null 2>&1 || true
  fi
  if [[ -n "${temp_dir:-}" ]]; then
    rm -rf "$temp_dir"
  fi
}
trap cleanup EXIT

echo "WARNING: this test will uninstall and reinstall $package_name"

adb shell bmgr enable true
transport_output=$(adb shell bmgr transport com.android.localtransport/.LocalTransport | tr -d '\r')
if [[ "$transport_output" != *"Selected transport"* ]]; then
  echo "Could not select the local backup transport. Output:" >&2
  printf '%s\n' "$transport_output" >&2
  exit 1
fi
adb shell settings put secure backup_local_transport_parameters 'is_encrypted=true'

backup_output=$(adb shell bmgr backupnow "$package_name" | tr -d '\r')
if ! grep -Fq "Package $package_name with result: Success" <<< "$backup_output"; then
  echo "Backup did not report success for $package_name. Output:" >&2
  printf '%s\n' "$backup_output" >&2
  exit 1
fi

apk_paths=$(adb shell pm path "$package_name" | tr -d '\r')
apk_files=()
while IFS= read -r apk_line; do
  [[ "$apk_line" == package:* ]] || continue
  apk_path=${apk_line#package:}
  apk_file="$temp_dir/$(basename "$apk_path")"
  adb pull "$apk_path" "$apk_file" >/dev/null
  if [[ ! -s "$apk_file" ]]; then
    echo "Failed to pull installed APK: $apk_path" >&2
    exit 1
  fi
  apk_files+=("$apk_file")
done <<< "$apk_paths"

if [[ ${#apk_files[@]} -eq 0 ]]; then
  echo "No installed APKs found for $package_name" >&2
  exit 1
fi

uninstall_output=$(adb shell pm uninstall --user 0 "$package_name" | tr -d '\r')
if [[ "$uninstall_output" != *"Success"* ]]; then
  echo "Failed to uninstall $package_name. Output:" >&2
  printf '%s\n' "$uninstall_output" >&2
  exit 1
fi

install_output=$(adb install-multiple -t --user 0 "${apk_files[@]}")
if [[ "$install_output" != *"Success"* ]]; then
  echo "Failed to reinstall APKs for $package_name. Output:" >&2
  printf '%s\n' "$install_output" >&2
  exit 1
fi

installed_paths=$(adb shell pm path "$package_name" | tr -d '\r' || true)
if [[ "$installed_paths" != package:* ]]; then
  echo "Reinstalled package $package_name is not present after install-multiple." >&2
  exit 1
fi

echo "Restore install completed for $package_name"
echo "Launch the app on the device and verify restored data before treating the restore test as passed."
