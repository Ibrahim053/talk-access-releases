#!/usr/bin/env bash
# يبني التطبيق بأدوات أندرويد مباشرة، بدون Gradle وبدون مكتبات: build.sh رقم_النسخة ملف.apk
set -euo pipefail
BUILD="$1"; NAME="$2"
# الاسم اللي يشوفه الناس. رقم البناء يبقى داخل التطبيق عشان التحديث
VERSION=$(tr -d '[:space:]' < ci/version.txt)
ROOT="$PWD"
O="$ROOT/out"
SDKMANAGER="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
(yes || true) | "$SDKMANAGER" --licenses > /dev/null
"$SDKMANAGER" "platforms;android-36" "build-tools;35.0.0" > /dev/null
T="$ANDROID_HOME/build-tools/35.0.0"
P="$ANDROID_HOME/platforms/android-36/android.jar"
rm -rf "$O"; mkdir -p "$O/gen" "$O/classes" "$O/dex"

# لغة Lua للإضافات: مشروع LuaJ المفتوح، برخصة MIT، ونضيف له عمليات Lua 5.3
mkdir -p "$O/luaj" "$O/lua" "$O/assets"
(cd "$O/luaj" && git init -q &&
  git fetch -q --depth 1 https://github.com/luaj/luaj daf3da94e3cdba0ac6a289148d7e38bd53d3fe64 &&
  git checkout -q FETCH_HEAD)
cp -r "$O/luaj/src/core/org" "$O/luaj/src/jse/org" "$O/lua/"
(cd "$O/lua/org/luaj/vm2" && rm -rf luajc script server parser ast lib/jme)
python3 -I ci/patch_luaj.py "$O/lua"
bash ci/ocr.sh "$O"
cp "$O/luaj/LICENSE"* "$O/assets/" 2> /dev/null || cp "$O/luaj/license.txt" "$O/assets/"

python3 -I engine/sounds.py engine/res/raw
"$T/aapt2" compile --dir engine/res -o "$O/res.zip"
# النسخة الثانية نفس الأولى برقم أكبر، عشان ينفحص التحديث من داخل التطبيق
for ADD in 0 1; do
  "$T/aapt2" link -o "$O/app$ADD.apk" -I "$P" -A "$O/assets" --manifest engine/AndroidManifest.xml --java "$O/gen" \
    --min-sdk-version 30 --target-sdk-version 34 --version-code "$((BUILD + ADD))" \
    --version-name "$VERSION" "$O/res.zip"
done
javac -nowarn -encoding UTF-8 -source 11 -target 11 -classpath "$P" -d "$O/classes" \
  $(find engine/src "$O/gen" "$O/lua" -name '*.java')
(cd "$O/classes" && jar cf ../classes.jar .)
# R8 يصغّر الكود ويسرّعه
cat > "$O/rules.pro" <<'R'
-keep public class com.talkaccess.reader.ReaderService
-keep public class com.talkaccess.reader.BrailleKeyboard
-keep public class * extends android.app.Activity
-keep public class com.talkaccess.reader.UpdateResult
# الإضافات تنادي هذي بالاسم
-keep class com.talkaccess.ext.** { *; }
-keep class org.luaj.vm2.** { *; }
-keep class com.googlecode.** { *; }
-keep class com.talkaccess.reader.TextReader { public static void load(...); }
-dontwarn org.luaj.**
-dontwarn javax.**
-keepattributes SourceFile,LineNumberTable
-dontobfuscate
R
java -cp "$T/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 30 --lib "$P" \
  --pg-conf "$O/rules.pro" --output "$O/dex" "$O/classes.jar"
# مفتاح التوقيع سر في إعدادات المشروع، وما ينكتب في الكود أبداً.
# بدونه تنبني نسخة للفحص فقط، بمفتاح مؤقت، وما تنشر.
if [ -n "${KEYSTORE_B64:-}" ] && [ -n "${KEYSTORE_PASSWORD:-}" ]; then
  printf '%s' "$KEYSTORE_B64" | base64 -di > "$O/key.p12"
  echo "signed=yes" >> "${GITHUB_OUTPUT:-/dev/null}"
else
  echo "مفتاح التوقيع غير موجود، فهذي نسخة للفحص فقط"
  export KEYSTORE_PASSWORD="temporary-$RANDOM"
  keytool -genkeypair -keystore "$O/key.p12" -storetype PKCS12 -alias talkaccess -keyalg RSA \
    -keysize 2048 -validity 30 -dname "CN=Test" -storepass:env KEYSTORE_PASSWORD
  echo "signed=no" >> "${GITHUB_OUTPUT:-/dev/null}"
fi
for ADD in 0 1; do
  (cd "$O/dex" && zip -q "../app$ADD.apk" classes.dex)
  "$T/zipalign" -f 4 "$O/app$ADD.apk" "$O/aligned$ADD.apk"
  OUTPUT="$NAME"; [ "$ADD" = 0 ] || OUTPUT=next.apk
  "$T/apksigner" sign --ks "$O/key.p12" --ks-type PKCS12 --ks-pass env:KEYSTORE_PASSWORD \
    --ks-key-alias talkaccess --out "$OUTPUT" "$O/aligned$ADD.apk"
  "$T/apksigner" verify --min-sdk-version 30 "$OUTPUT"
done
rm -f "$O/key.p12"
echo "حجم الملف: $(du -k "$NAME" | cut -f1) كيلوبايت"
