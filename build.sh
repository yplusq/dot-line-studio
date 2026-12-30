#!/usr/bin/env bash
set -euo pipefail

ROOT="/home/antigravity/DotLineStudio"
BT="/opt/android-sdk/build-tools/35.0.0"
AJAR="/opt/android-sdk/platforms/android-35/android.jar"
WORK="$ROOT/build"
DIST="$ROOT/dist"
KS="$WORK/dotline_release.keystore"

rm -rf "$WORK/tpl" "$WORK/app"
mkdir -p "$WORK/tpl/gen" "$WORK/tpl/classes" "$WORK/tpl/dex" \
         "$WORK/app/gen" "$WORK/app/classes" "$WORK/app/dex" "$DIST"

echo "=== 1. Building template icon pack APK ==="
"$BT/aapt2" compile --dir "$ROOT/template/res" -o "$WORK/tpl/res.zip"
"$BT/aapt2" link \
  -o "$WORK/tpl/unsigned.apk" \
  -I "$AJAR" \
  --manifest "$ROOT/template/AndroidManifest.xml" \
  --java "$WORK/tpl/gen" \
  --auto-add-overlay \
  -0 png -0 arsc \
  "$WORK/tpl/res.zip"

javac --release 11 -cp "$AJAR" -d "$WORK/tpl/classes" \
  "$WORK/tpl/gen/com/dotline/pack/generated/R.java" \
  "$ROOT/template/src/com/dotline/pack/PackInfoActivity.java"

"$BT/d8" --lib "$AJAR" --min-api 26 --output "$WORK/tpl/dex" \
  $(find "$WORK/tpl/classes" -name '*.class')

cp "$WORK/tpl/unsigned.apk" "$ROOT/app/assets/iconpack_template.apk"
zip -q -j -0 "$ROOT/app/assets/iconpack_template.apk" "$WORK/tpl/dex/classes.dex"

echo "=== 2. Building DotLine Studio APK ==="
"$BT/aapt2" compile --dir "$ROOT/app/res" -o "$WORK/app/res.zip"
"$BT/aapt2" link \
  -o "$WORK/app/unsigned.apk" \
  -I "$AJAR" \
  --manifest "$ROOT/app/AndroidManifest.xml" \
  --java "$WORK/app/gen" \
  -A "$ROOT/app/assets" \
  --auto-add-overlay \
  -0 png -0 arsc -0 apk \
  "$WORK/app/res.zip"

javac --release 11 -cp "$AJAR" -d "$WORK/app/classes" \
  $(find "$WORK/app/gen" -name '*.java') \
  $(find "$ROOT/app/src" -name '*.java')

"$BT/d8" --lib "$AJAR" --min-api 26 --output "$WORK/app/dex" \
  $(find "$WORK/app/classes" -name '*.class')

cp "$WORK/app/unsigned.apk" "$WORK/app/withdex.apk"
zip -q -j -0 "$WORK/app/withdex.apk" "$WORK/app/dex/classes.dex"

"$BT/zipalign" -f -p 4 "$WORK/app/withdex.apk" "$WORK/app/aligned.apk"

if [ ! -f "$KS" ]; then
  keytool -genkeypair -v \
    -keystore "$KS" \
    -storepass dotline123 -keypass dotline123 \
    -alias dotline \
    -keyalg RSA -keysize 2048 -validity 9125 \
    -dname "CN=DotLine Studio, O=DotLine, C=DE" >/dev/null 2>&1
fi

"$BT/apksigner" sign \
  --ks "$KS" \
  --ks-pass pass:dotline123 \
  --key-pass pass:dotline123 \
  --ks-key-alias dotline \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$DIST/DotLineStudio.apk" \
  "$WORK/app/aligned.apk"

echo "=== 3. Verifying DotLineStudio.apk ==="
"$BT/zipalign" -c 4 "$DIST/DotLineStudio.apk"
"$BT/apksigner" verify --verbose "$DIST/DotLineStudio.apk"
"$BT/aapt2" dump badging "$DIST/DotLineStudio.apk" | head -n 15
ls -lh "$DIST/DotLineStudio.apk"
echo "BUILD COMPLETE: $DIST/DotLineStudio.apk"
