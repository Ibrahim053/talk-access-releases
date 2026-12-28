#!/usr/bin/env bash
# يجمع نتائج الفحص، وينشر النسخة إذا نجحت كلها، أو يفتح تقرير
# publish.sh رقم_النسخة ملف.apk نتيجة_البناء نتيجة_الفحص موقّعة كل_الإصدارات
set -uo pipefail
BUILD="$1"; NAME="$2"; BUILT="$3"; TESTED="$4"; SIGNED="$5"; ALL="$6"
{
  cat engine/NOTES.md
  echo; echo "### نتيجة الاختبار الآلي"
  cat logs/*.txt 2> /dev/null | grep -E "^(سليم|error|السرعة|الذاكرة|إيماءات)" | grep -v "الإيماءة:" | sed 's/^/- /' | cut -c1-200
} > notes.md

if [ "$BUILT" = success ] && [ "$TESTED" = success ] && [ "$ALL" = yes ] && [ "$SIGNED" = yes ]; then
  # حزمة قراءة الصور تنرفع مرة وحدة، إلا إذا تغيرت
  KEY=$(unzip -p "$NAME" assets/ocr.txt | head -1)
  gh release view "ocr-$KEY" > /dev/null 2>&1 ||
    gh release create "ocr-$KEY" ocr-*.zip --prerelease --title "حزمة قراءة النص من الصور" \
      --notes "ينزلها توك اكسس لحاله. ما تحتاج تنزلها بنفسك." || exit 1
  gh release create "build-$BUILD" "$NAME" --prerelease --title "توك اكسس السريع $BUILD" --notes-file notes.md
  exit $?
fi

TITLE="فشل البناء $BUILD"
[ "$TESTED" = success ] && TITLE="نجح الفحص $BUILD، ولم تنشر النسخة"
{
  echo "البناء: $BUILT، الفحص: $TESTED، موقّعة: ${SIGNED:-لا}، كل الإصدارات: $ALL"
  echo; echo '```'
  cat logs/*.txt 2> /dev/null | grep -E "error:|^سليم: أندرويد [0-9]*: كل" | cut -c1-300 | head -120
  for file in logs/*.txt; do
    [ -f "$file" ] || continue
    # الجوال اللي نجح يكفي منه القياس
    if grep -q "كل الفحوص" "$file"; then
      echo "----- $file"; grep -E "^(السرعة|scroll|الذاكرة|عند الفتح|الكتابة|الشريط|محركات)" "$file" | cut -c1-250
    else
      echo "----- $file"; grep -vE "^(سليم|scroll|السرعة|total|drwx|-rw|/data|I/|V/|$)" "$file" | tail -120 | cut -c1-320
    fi
  done
  echo '```'
} | head -c 60000 > report.md
gh issue create --title "$TITLE" --body-file report.md
