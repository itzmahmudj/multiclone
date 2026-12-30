#!/usr/bin/env bash
# Build a local app that we own, with and without a French config split.
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:?Set ANDROID_HOME}"
tools="$sdk/build-tools/35.0.0"
platform="$sdk/platforms/android-35/android.jar"
out="../../../build/fixtures"
mkdir -p "$out"/{classes,gen}
"$tools/aapt2" compile --dir res -o "$out/res.zip"
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml -o "$out/single.apk" --java "$out/gen" "$out/res.zip"
"$tools/aapt2" link -I "$platform" --manifest AndroidManifest.xml -o "$out/base.apk" --split "$out/fr.apk:fr" "$out/res.zip"
javac --release 8 -cp "$platform" -d "$out/classes" "$out/gen/dev/echo/sample/R.java" java/*.java ../../../../cache-sdk/java/dev/multiclone/cache/*.java
"$tools/d8" --min-api 26 --lib "$platform" --output "$out" "$out"/classes/dev/echo/sample/*.class "$out"/classes/dev/multiclone/cache/*.class
mkdir -p "$out/v2"
sed 's/versionCode="1"/versionCode="2"/; s/versionName="1.0"/versionName="2.0"/' AndroidManifest.xml > "$out/v2/AndroidManifest.xml"
"$tools/aapt2" link -I "$platform" --manifest "$out/v2/AndroidManifest.xml" -o "$out/newer.apk" "$out/res.zip"
for apk in single base newer; do
    (cd "$out"; zip -q -0 "$apk.apk" classes.dex)
done
if [[ ! -f "$out/test.p12" ]]; then
    keytool -genkeypair -alias testing -keystore "$out/test.p12" -storetype PKCS12 -keyalg EC -groupname secp256r1 -storepass testonly -dname "CN=Multi Clone fixture" -validity 365
fi
