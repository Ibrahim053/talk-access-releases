#!/usr/bin/env bash
# يجهز قراءة النص من الصور: ocr.sh مجلد_البناء
# المكتبة Tesseract4Android برخصة Apache 2.0. تنزل في الجوال لحالها عند أول استعمال، فيبقى التطبيق خفيف.
set -euo pipefail
O="$1"
ROOT="$PWD"
TAG=4.9.0
COMMIT=15c534717b1cb58261b58d4e4c1200c7f81f668c
DATA=https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/65727574dfcd264acbb0c3e07860e4e9e9b22185
rm -rf "$O/ocr"; mkdir -p "$O/ocr"; cd "$O/ocr"
# كود الجافا، والمكتبات نفسها تنفتح من المجلد اللي نزلت فيه
git init -q source; cd source
git config core.sparseCheckout true
printf '/tesseract4android/src/main/java/\n/LICENSE\n' > .git/info/sparse-checkout
git remote add origin https://github.com/adaptech-cz/Tesseract4Android
git fetch -q --depth 1 --filter=blob:none origin "$COMMIT" && git checkout -q FETCH_HEAD
cp LICENSE "$O/assets/LICENSE-tesseract"
cp -r tesseract4android/src/main/java/com "$O/lua/"
grep -rl 'System.loadLibrary' "$O/lua/com/googlecode" |
  xargs sed -i 's/System\.loadLibrary(/com.talkaccess.reader.TextReader.load(/'
mkdir -p "$O/lua/androidx/annotation" "$O/lua/cz/adaptech/tesseract4android"
echo 'package cz.adaptech.tesseract4android; public final class BuildConfig { public static final String FLAVOR = "standard"; }' \
  > "$O/lua/cz/adaptech/tesseract4android/BuildConfig.java"
for NAME in WorkerThread Keep NonNull ColorInt; do
  echo "package androidx.annotation; public @interface $NAME {}" > "$O/lua/androidx/annotation/$NAME.java"
done
cat > "$O/lua/androidx/annotation/Size.java" <<'J'
package androidx.annotation;
public @interface Size { long value() default -1; long min() default 0; long max() default 0; long multiple() default 1; }
J
cat > "$O/lua/androidx/annotation/IntRange.java" <<'J'
package androidx.annotation;
public @interface IntRange { long from() default 0; long to() default 0; }
J
cat > "$O/lua/androidx/annotation/FloatRange.java" <<'J'
package androidx.annotation;
public @interface FloatRange { double from() default 0; double to() default 0; boolean fromInclusive() default true; boolean toInclusive() default true; }
J
cat > "$O/lua/androidx/annotation/IntDef.java" <<'J'
package androidx.annotation;
public @interface IntDef { int[] value() default {}; boolean flag() default false; boolean open() default false; }
J
cd "$O/ocr"
curl -fsSL --retry 5 --retry-all-errors --connect-timeout 20 --max-time 90 -o t.aar \
  "https://jitpack.io/cz/adaptech/tesseract4android/tesseract4android/$TAG/tesseract4android-$TAG.aar"
sha256sum t.aar
curl -fsSL --retry 5 --retry-all-errors --connect-timeout 20 --max-time 90 -o ara.traineddata "$DATA/ara.traineddata"
curl -fsSL --retry 5 --retry-all-errors --connect-timeout 20 --max-time 90 -o eng.traineddata "$DATA/eng.traineddata"
echo 'e3206d3dc87fd50c24a0fb9f01838615911d25168f4e64415244b67d2bb3e729  ara.traineddata
7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2  eng.traineddata' | sha256sum -c
unzip -q t.aar 'jni/*'
# نفس الملفات تعطي نفس الحزمة دايماً، فما تنزل مرة ثانية مع كل تحديث
python3 -I - <<'P'
import glob, hashlib, os, zipfile
lines = []
for folder in sorted(glob.glob("jni/*")):
    abi = os.path.basename(folder)
    files = [(f, os.path.basename(f)) for f in sorted(glob.glob(folder + "/*.so"))]
    files += [("ara.traineddata", "tessdata/ara.traineddata"), ("eng.traineddata", "tessdata/eng.traineddata")]
    name = "ocr-%s.zip" % abi
    with zipfile.ZipFile(name, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as pack:
        for path, inside in files:
            info = zipfile.ZipInfo(inside, (2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            pack.writestr(info, open(path, "rb").read())
    data = open(name, "rb").read()
    lines.append("%s %s %d" % (abi, hashlib.sha256(data).hexdigest(), len(data)))
key = hashlib.sha256("\n".join(lines).encode()).hexdigest()[:12]
with open("ocr.txt", "w") as out:
    out.write("\n".join([key] + lines) + "\n")
P
cat ocr.txt
cp ocr.txt "$O/assets/"
# والمستجدات تنعرض داخل التطبيق
cp "$ROOT/engine/NOTES.md" "$O/assets/news-ar.txt"; cp "$ROOT/engine/NOTES.en.md" "$O/assets/news-en.txt"
cp ocr-*.zip "$ROOT/"
