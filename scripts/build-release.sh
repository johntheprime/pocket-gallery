#!/usr/bin/env bash
# Build a signed release APK and copy it somewhere installable.
#
# Usage:
#   ./scripts/build-release.sh [--no-copy]
#
# - Parses versionName/versionCode from app/build.gradle.kts (single-line
#   literals; keep them that way).
# - Signing material lives in secrets/keystore.properties (gitignored); the
#   script refuses to ship an UNSIGNED apk silently — it fails if signing
#   config is absent.
# - Copy destination: /storage/emulated/0/Download on Termux/Linux,
#   ./dist/ on macOS (then install via ./scripts/adb-wireless.sh install-release
#   or `adb install -r`).
#
# bash 3.2 compatible: no mapfile, no ${var^}.

set -euo pipefail
cd "$(dirname "$0")/.."

NO_COPY=0
GRADLE_ARGS=""
for a in "$@"; do
  case "$a" in
    --no-copy) NO_COPY=1 ;;
    *) GRADLE_ARGS="$GRADLE_ARGS $a" ;;
  esac
done

# JBR fallback (bare ./gradlew cannot find Java on macOS).
if [ -z "${JAVA_HOME:-}" ]; then
  JBR="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  if [ -x "$JBR/bin/java" ]; then
    export JAVA_HOME="$JBR"
    export PATH="$JAVA_HOME/bin:$PATH"
  fi
fi

VERSION_NAME="$(sed -n 's/^        versionName = "\(.*\)"$/\1/p' app/build.gradle.kts)"
VERSION_CODE="$(sed -n 's/^        versionCode = \([0-9]*\)$/\1/p' app/build.gradle.kts)"
[ -n "$VERSION_NAME" ] && [ -n "$VERSION_CODE" ] || { echo "[FAIL] cannot parse versionName/versionCode" >&2; exit 1; }

# shellcheck disable=SC2086
./gradlew assembleRelease --stacktrace $GRADLE_ARGS

OUT="app/build/outputs/apk/release/app-release.apk"
[ -f "$OUT" ] || { echo "[FAIL] $OUT missing" >&2; exit 1; }

# minSdk 31 → AGP signs with the v2/v3 APK Signature Schemes only (no v1 JAR
# signature), so verify with apksigner, not jarsigner.
# Resolve the SDK instead of hardcoding the macOS path.
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for candidate in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" "/opt/android-sdk"; do
    if [ -d "$candidate" ]; then SDK="$candidate"; break; fi
  done
fi
APKSIGNER=""
if [ -n "$SDK" ] && [ -d "$SDK/build-tools" ]; then
  APKSIGNER="$(ls "$SDK/build-tools/"*/apksigner 2>/dev/null | sort -V | tail -1 || true)"
fi
if [ -z "$APKSIGNER" ]; then
  APKSIGNER="$(command -v apksigner || true)"
fi
if [ -n "$APKSIGNER" ] && "$APKSIGNER" verify --print-certs "$OUT" >/dev/null 2>&1; then
  echo "[OK] signed release: $OUT (v$VERSION_NAME / code $VERSION_CODE)"
else
  echo "[FAIL] APK is UNSIGNED — missing secrets/keystore.properties?" >&2
  exit 1
fi

if [ "$NO_COPY" = "1" ]; then
  echo "[OK] signed release left at $OUT"
  exit 0
fi

NAME="pocket-gallery-$VERSION_NAME.apk"

case "$(uname -s)" in
  Darwin)
    mkdir -p dist
    cp "$OUT" "dist/$NAME"
    echo "[OK] copied to dist/$NAME — install with: ./scripts/adb-wireless.sh install-release"
    ;;
  *)
    DEST="/storage/emulated/0/Download/$NAME"
    cp "$OUT" "$DEST" 2>/dev/null && echo "[OK] copied to $DEST" \
      || echo "[OK] APK: $OUT (copy to phone failed; use adb-wireless.sh)"
    ;;
esac
