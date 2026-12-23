#!/bin/bash
# Unsigned Release packages for sideloading (AltStore / Sideloadly re-sign on install).
#   scripts/package.sh [outdir]   → STV-<ver>-unsigned.ipa  +  STV-<ver>-simulator.app.zip
# Version comes from project.yml.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="${1:-$PWD/dist}"
VER=$(awk -F'"' '/MARKETING_VERSION/{print $2; exit}' project.yml)
BUILD=$(awk -F'"' '/CURRENT_PROJECT_VERSION/{print $2; exit}' project.yml)
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
LOG_DIR="${STV_BUILD_LOG_DIR:-$OUT/logs}"
mkdir -p "$LOG_DIR"
xcodegen generate >/dev/null
common=(-project Jiebudiao.xcodeproj -scheme Jiebudiao -configuration Release CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="")

xcodebuild "${common[@]}" -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath DerivedDataRelease build 2>&1 | tee "$LOG_DIR/ios.log"
APP_PLIST=DerivedDataRelease/Build/Products/Release-iphoneos/Jiebudiao.app/Info.plist
[[ "$(/usr/libexec/PlistBuddy -c 'Print CFBundleShortVersionString' "$APP_PLIST")" == "$VER" ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print CFBundleVersion' "$APP_PLIST")" == "$BUILD" ]]
if [[ "${STV_BUILD_SIMULATOR:-1}" == "1" || "${STV_RUN_TESTS:-0}" == "1" ]]; then
SIM_ARCH=$(uname -m)
xcodebuild "${common[@]}" -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' ARCHS="$SIM_ARCH" ONLY_ACTIVE_ARCH=YES ENABLE_TESTABILITY=YES -derivedDataPath DerivedDataRelease build 2>&1 | tee "$LOG_DIR/simulator.log"
fi

STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
mkdir -p "$STAGE/Payload"
cp -R DerivedDataRelease/Build/Products/Release-iphoneos/Jiebudiao.app "$STAGE/Payload/"
NAME="${STV_PKG_NAME:-${VER}b${BUILD}}"
IPA="$OUT/Jiebudiao-$NAME-unsigned.ipa"
rm -f "$IPA"; (cd "$STAGE" && zip -qry "$IPA" Payload)
if [[ "${STV_BUILD_SIMULATOR:-1}" == "1" || "${STV_RUN_TESTS:-0}" == "1" ]]; then
  SIMZIP="$OUT/Jiebudiao-$NAME-simulator.app.zip"
  rm -f "$SIMZIP"; (cd DerivedDataRelease/Build/Products/Release-iphonesimulator && zip -qry "$SIMZIP" Jiebudiao.app)
  shasum -a 256 "$SIMZIP"
fi
rm -rf "$STAGE"
echo "version $VER ($BUILD)"
ls -l "$IPA"
shasum -a 256 "$IPA"
