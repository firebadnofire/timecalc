#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

tag="${FORGEJO_REF_NAME:-${GITHUB_REF_NAME:?Missing release tag}}"
if [[ ! "$tag" =~ ^[vV][0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z]+([.-][0-9A-Za-z]+)*)?$ ]]; then
  echo "Use a v/V major.minor.patch tag, optionally ending in a prerelease suffix." >&2
  exit 1
fi

for secret in KEY_ALIAS KEY_PASSWORD KEYSTORE_BASE64 KEYSTORE_PASSWORD; do
  if [[ -z "${!secret:-}" ]]; then
    echo "Missing required secret: $secret" >&2
    exit 1
  fi
done

umask 077
signing_dir="$(mktemp -d "${RUNNER_TEMP:-/tmp}/timecalc-signing.XXXXXX")"
trap 'rm -f -- "$signing_dir/release.keystore"; rmdir -- "$signing_dir"' EXIT
export RELEASE_KEYSTORE_PATH="$signing_dir/release.keystore"
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$RELEASE_KEYSTORE_PATH"
unset KEYSTORE_BASE64

bash ./gradlew --no-daemon --no-configuration-cache :app:assembleRelease :app:lintRelease
shopt -s nullglob
apks=(app/build/outputs/apk/release/*.apk)
if [[ "${#apks[@]}" != 1 ]]; then
  echo "Expected a single release APK, found ${#apks[@]}." >&2
  exit 1
fi
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Missing Android SDK path}}"
java -jar "$sdk/build-tools/36.0.0/lib/apksigner.jar" verify --verbose --print-certs "${apks[0]}"

mkdir -p dist
cp "${apks[0]}" "dist/timecalc-$tag.apk"
