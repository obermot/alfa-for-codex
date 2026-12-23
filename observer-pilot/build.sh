#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:?}"
# Reuse installed platform and build tools; no new dependencies or Gradle.
platform=""
for version in 36 35 34; do
  if [[ -f "$sdk/platforms/android-$version/android.jar" ]]; then platform="$sdk/platforms/android-$version/android.jar"; break; fi
done
test -n "$platform"
bt="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | while read -r p; do if [[ -x "$p/aapt2" && -x "$p/d8" && -x "$p/apksigner" && -x "$p/zipalign" ]]; then echo "$p"; fi; done | tail -1)"
test -n "$bt"
mkdir -p build/generated build/classes build/dex
"$bt/aapt2" compile --dir res -o build/res.zip
"$bt/aapt2" link -I "$platform" --manifest AndroidManifest.xml --java build/generated -o build/unsigned.apk build/res.zip
javac -source 8 -target 8 -classpath "$platform" -d build/classes $(find src build/generated -name '*.java')
"$bt/d8" --lib "$platform" --min-api 23 --output build/dex $(find build/classes -name '*.class')
zip -j build/unsigned.apk build/dex/classes.dex
"$bt/zipalign" -f 4 build/unsigned.apk build/aligned.apk
key="$(mktemp -d)/synthetic.p12"
trap 'rm -rf "$(dirname "$key")"' EXIT
keytool -genkeypair -keystore "$key" -storepass synthetic-test-only -keypass synthetic-test-only -alias fixture -keyalg RSA -keysize 2048 -validity 2 -dname CN=SyntheticFixture -noprompt
"$bt/apksigner" sign --ks "$key" --ks-pass pass:synthetic-test-only --key-pass pass:synthetic-test-only --out build/fixture.apk build/aligned.apk
"$bt/apksigner" verify build/fixture.apk
sha256sum build/fixture.apk
