#!/usr/bin/env bash
# Build signed per-ABI release APKs and copy them somewhere installable.
#
# Usage:
#   ./scripts/build-release.sh [--no-copy] [--adb]
#
# - Parses versionName/versionCode from app/build.gradle.kts (single-line
#   literals; keep them that way).
# - Signing material lives in secrets/keystore.properties (gitignored); the
#   script refuses to ship UNSIGNED APKs silently — it fails if signing
#   config is absent.
# - Outputs one standalone APK per ABI (arm64-v8a, armeabi-v7a, x86_64, x86)
#   so a phone only downloads the native libraries it needs.
# - Copy destination: /storage/emulated/0/Download on Termux/Linux,
#   ./dist/ on macOS (then install via ./scripts/adb-wireless.sh install-release
#   or `adb install -r`).
# - --adb installs the matching per-ABI signed APK directly on the connected
#   device (USB or an already-connected wireless ADB target) and skips the copy
#   step. Use ADB_SERIAL to pick a device when more than one is attached.
#
# bash 3.2 compatible: no mapfile, no ${var^}.

set -euo pipefail
cd "$(dirname "$0")/.."

NO_COPY=0
INSTALL_ADB=0
GRADLE_ARGS=""
for a in "$@"; do
  case "$a" in
    --no-copy) NO_COPY=1 ;;
    --adb) INSTALL_ADB=1 ;;
    -h|--help) sed -n '1,/^set -euo pipefail/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) GRADLE_ARGS="$GRADLE_ARGS $a" ;;
  esac
done

ABIS="arm64-v8a armeabi-v7a x86_64 x86"
APK_DIR="app/build/outputs/apk/release"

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

# Guard against shipping two APKs with the same (or lower) versionCode, which
# would not upgrade in place on the device. Each release bumps versionCode in
# its own commit, so the previous commit's build.gradle.kts holds the last
# shipped value (AGENTS.md: versionCode always increments by 1).
PREV_CODE=""
if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  # Docs-only follow-up commits (e.g. "docs: record ... hash") keep the same
  # versionCode as the app commit, so scan recent commits for the last shipped
  # code instead of assuming HEAD~1 is a different release.
  # Distinct codes, newest last; the previous release is the second-highest,
  # because HEAD is always the current code (possibly repeated by a docs commit).
  PREV_CODE="$(for rev in $(git rev-list -n 10 HEAD); do
    git show "$rev:app/build.gradle.kts" 2>/dev/null \
      | sed -n 's/^        versionCode = \([0-9]*\)$/\1/p' | tail -n 1
  done | sort -nu | tail -n 2 | head -n 1)"
fi
[ "$VERSION_CODE" -gt 0 ] 2>/dev/null || { echo "[FAIL] versionCode is not a positive integer: $VERSION_CODE" >&2; exit 1; }
if [ -n "$PREV_CODE" ]; then
  [ "$VERSION_CODE" -gt "$PREV_CODE" ] 2>/dev/null || {
    echo "[FAIL] versionCode $VERSION_CODE is not greater than the previous release's $PREV_CODE" >&2
    echo "    Bump versionCode in app/build.gradle.kts before releasing (AGENTS.md: versionCode always +1)." >&2
    exit 1
  }
fi

# shellcheck disable=SC2086
./gradlew assembleRelease --stacktrace $GRADLE_ARGS

for abi in $ABIS; do
  OUT="$APK_DIR/app-${abi}-release.apk"
  [ -f "$OUT" ] || { echo "[FAIL] $OUT missing" >&2; exit 1; }
done

# minSdk 31 → AGP signs with the v2/v3 APK Signature Schemes only (no v1 JAR
# signature), so verify with apksigner, not jarsigner.
# Resolve the SDK instead of hardcoding the macOS path.
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
  for candidate in \
    "$HOME/Library/Android/sdk" \
    "$HOME/Android/Sdk" \
    "$HOME/android-sdk" \
    "/root/android-sdk" \
    "/opt/android-sdk"; do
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
for abi in $ABIS; do
  OUT="$APK_DIR/app-${abi}-release.apk"
  if [ -n "$APKSIGNER" ] && "$APKSIGNER" verify --print-certs "$OUT" >/dev/null 2>&1; then
    echo "[OK] signed release ($abi): $OUT (v$VERSION_NAME / code $VERSION_CODE)"
  else
    echo "[FAIL] APK is UNSIGNED — missing secrets/keystore.properties? ($OUT)" >&2
    exit 1
  fi
done

if [ "$INSTALL_ADB" = "1" ]; then
  ADB_BIN="${ADB:-}"
  if [ -z "$ADB_BIN" ] && command -v adb >/dev/null 2>&1; then
    ADB_BIN="$(command -v adb)"
  fi
  if [ -z "$ADB_BIN" ] && [ -n "$SDK" ] && [ -x "$SDK/platform-tools/adb" ]; then
    ADB_BIN="$SDK/platform-tools/adb"
  fi
  [ -n "$ADB_BIN" ] || { echo "[FAIL] adb not found (set ADB=/path/to/adb)" >&2; exit 1; }

  SERIAL="${ADB_SERIAL:-}"
  if [ -z "$SERIAL" ]; then
    SERIAL="$("$ADB_BIN" devices | awk 'NR>1 && $2=="device" {print $1; exit}')"
  fi
  [ -n "$SERIAL" ] || {
    echo "[FAIL] no ADB device. Connect one first:" >&2
    echo "  ./scripts/adb-wireless.sh pair <ip:port> <code>   # first time" >&2
    echo "  ./scripts/adb-wireless.sh connect <phone-ip>" >&2
    exit 1
  }

  DEVICE_ABI="$("$ADB_BIN" -s "$SERIAL" shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r' | head -1 || true)"
  case "$DEVICE_ABI" in
    arm64-v8a|armeabi-v7a|x86_64|x86) ;;
    *) echo "[FAIL] unsupported or unknown device ABI: '${DEVICE_ABI:-empty}'" >&2; exit 1 ;;
  esac
  OUT="$APK_DIR/app-${DEVICE_ABI}-release.apk"

  echo "[..] adb -s $SERIAL install -r $OUT"
  if ! "$ADB_BIN" -s "$SERIAL" install -r "$OUT"; then
    echo "[FAIL] adb install failed (debug/release key clash? ALLOW_UNINSTALL=1 is handled by adb-wireless.sh)" >&2
    exit 1
  fi
  "$ADB_BIN" -s "$SERIAL" shell am force-stop com.pocketgallery >/dev/null 2>&1 || true
  "$ADB_BIN" -s "$SERIAL" shell am start -n com.pocketgallery/.MainActivity >/dev/null 2>&1 || true
  echo "[OK] installed release ($DEVICE_ABI) on $SERIAL (v$VERSION_NAME / code $VERSION_CODE)"
  exit 0
fi

if [ "$NO_COPY" = "1" ]; then
  for abi in $ABIS; do
    echo "[OK] signed release ($abi) left at $APK_DIR/app-${abi}-release.apk"
  done
  exit 0
fi

case "$(uname -s)" in
  Darwin)
    mkdir -p dist
    for abi in $ABIS; do
      NAME="pocket-gallery-$VERSION_NAME-$abi.apk"
      cp "$APK_DIR/app-${abi}-release.apk" "dist/$NAME"
    done
    echo "[OK] copied per-ABI APKs to dist/ — install with: ./scripts/adb-wireless.sh install-release"
    ;;
  *)
    DEST="/storage/emulated/0/Download"
    OK=0
    for abi in $ABIS; do
      NAME="pocket-gallery-$VERSION_NAME-$abi.apk"
      if cp "$APK_DIR/app-${abi}-release.apk" "$DEST/$NAME" 2>/dev/null; then
        OK=$((OK + 1))
      else
        echo "[OK] APK ($abi): $APK_DIR/app-${abi}-release.apk (copy to phone failed; use adb-wireless.sh)"
      fi
    done
    if [ "$OK" -gt 0 ]; then
      echo "[OK] copied $OK per-ABI APKs to $DEST"
    fi
    ;;
esac
