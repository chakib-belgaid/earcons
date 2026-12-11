#!/usr/bin/env bash
# Builds build/earcons.apk with the bare SDK tools (no Gradle): aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Files in local/ (git-ignored: your own categories.json and tones/<category>.wav|.ogg) replace the bundled
# ones; NO_LOCAL=1 builds the stock defaults.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
ANDROID_JAR="$SDK/platforms/${PLATFORM:-android-36}/android.jar"
KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
VERSION_CODE=2
VERSION_NAME=0.2.0
OUT=build

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

# Bundled assets, with local/ laid over them.
cp -R assets "$OUT/assets"
if [ -d local ] && [ "${NO_LOCAL:-0}" != 1 ]; then
  if [ -f local/categories.json ]; then cp local/categories.json "$OUT/assets/categories.json"; fi
  for tone in local/tones/*.wav local/tones/*.ogg; do
    [ -f "$tone" ] || continue
    name=$(basename "$tone")
    rm -f "$OUT/assets/tones/${name%.*}".*   # a local .ogg must not lose to a bundled .wav
    cp "$tone" "$OUT/assets/tones/$name"
  done
  echo "using local/ overrides"
fi

# Resources (icon, colours, theme, glyphs) compile to flat files; link also writes R.java.
# Tones must stay uncompressed so SoundPool can open them as asset file descriptors.
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unaligned.apk" -I "$ANDROID_JAR" --manifest AndroidManifest.xml -A "$OUT/assets" \
  --java "$OUT/gen" "$OUT/res.zip" \
  --min-sdk-version 30 --target-sdk-version 36 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -0 wav -0 ogg

javac --release 11 -Xlint:all,-options -Werror -classpath "$ANDROID_JAR" -d "$OUT/classes" $(find src "$OUT/gen" -name '*.java')
"$BT/d8" --min-api 30 --lib "$ANDROID_JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
(cd "$OUT/dex" && zip -q -j ../unaligned.apk classes.dex)

# A fresh machine (or CI) has no debug keystore yet: make one the way Android Studio would.
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null
fi
"$BT/zipalign" -p -f 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --ks-key-alias androiddebugkey \
  --out "$OUT/earcons.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$OUT/earcons.apk"
echo "built $OUT/earcons.apk ($VERSION_NAME)"
