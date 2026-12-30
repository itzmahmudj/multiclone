#!/usr/bin/env bash
# Used both by GitHub Actions and by local developers after the fixture tests.
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
fixtures=app/build/fixtures
mkdir -p dist
cp app/build/outputs/apk/debug/app-debug.apk dist/MultiClone-debug.apk
"$tools/zipalign" -f -P 16 4 "$fixtures/single.apk" "$fixtures/demo-aligned.apk"
"$tools/apksigner" sign --ks "$fixtures/test.p12" --ks-pass pass:testonly --v4-signing-enabled false \
  --out dist/EchoSample.apk "$fixtures/demo-aligned.apk"
"$tools/zipalign" -f -P 16 4 "$fixtures/newer.apk" "$fixtures/v2-aligned.apk"
"$tools/apksigner" sign --ks "$fixtures/test.p12" --ks-pass pass:testonly --v4-signing-enabled false --out dist/EchoSample-v2.apk "$fixtures/v2-aligned.apk"
for apk in dist/MultiClone-debug.apk dist/EchoSample.apk dist/EchoSample-v2.apk "$fixtures/upgraded/base.apk" "$fixtures/dev.echo.singlecopy/base.apk" \
    "$fixtures/dev.echo.splitcopy/base.apk" "$fixtures/dev.echo.splitcopy/split_1.apk"; do
  "$tools/apksigner" verify --min-sdk-version 26 --verbose "$apk"
  "$tools/zipalign" -c -P 16 4 "$apk"
done
for apk in "$fixtures"/dev.echo.*copy/*.apk; do
  "$tools/apksigner" verify --min-sdk-version 18 --max-sdk-version 23 "$apk"
done
"$tools/aapt2" dump badging dist/MultiClone-debug.apk | grep "name='com.multiclone.app'"
"$tools/aapt2" dump badging "$fixtures/dev.echo.singlecopy/base.apk" | grep "name='dev.echo.singlecopy'"
"$tools/aapt2" dump badging "$fixtures/dev.echo.splitcopy/split_1.apk" | grep "name='dev.echo.splitcopy'.*split='config.fr'"
"$tools/aapt2" dump resources "$fixtures/dev.echo.splitcopy/base.apk" | grep "mipmap/mc_launcher"
"$tools/aapt2" dump xmltree "$fixtures/dev.echo.singlecopy/base.apk" --file AndroidManifest.xml | grep 'dev.echo.singlecopy.files;dev.echo.singlecopy.other.demo.files'
"$tools/aapt2" dump xmltree "$fixtures/dev.echo.splitcopy/base.apk" --file AndroidManifest.xml | grep 'dev.echo.splitcopy.mc_cache'
"$tools/aapt2" dump badging "$fixtures/upgraded/base.apk" | grep "name='dev.echo.singlecopy'.*versionCode='2'"
cert() { "$tools/apksigner" verify --print-certs "$1" | grep 'certificate SHA-256 digest'; }
test "$(cert dist/EchoSample.apk)" = "$(cert dist/EchoSample-v2.apk)"
test "$(cert "$fixtures/dev.echo.singlecopy/base.apk")" = "$(cert "$fixtures/upgraded/base.apk")"
python3 scripts/check_resources.py
(cd dist && sha256sum MultiClone-debug.apk EchoSample.apk EchoSample-v2.apk > SHA256SUMS)
