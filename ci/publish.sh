#!/usr/bin/env bash
# يجمع نتائج الفحص، وينشر النسخة إذا نجحت كلها، أو يفتح تقرير
# publish.sh رقم_النسخة ملف.apk نتيجة_البناء نتيجة_الفحص موقّعة كل_الإصدارات
set -uo pipefail
# نسخ ما يبغاها صاحب المشروع منشورة: تصير مسودة، ما يشوفها أحد، وما تنحذف
for HELD in $(cat ci/hold.txt 2> /dev/null); do
  gh release edit "build-$HELD" --draft || true
done
BUILD="$1"; NAME="$2"; BUILT="$3"; TESTED="$4"; SIGNED="$5"; ALL="$6"
{
  cat engine/NOTES.md
  # التطبيق يعرض الجزء اللي بلغة الجوال
  echo; echo "<!-- en -->"; echo; cat engine/NOTES.en.md
  echo; echo "### نتيجة الاختبار الآلي"
  cat logs/*.txt 2> /dev/null | grep -E "^(سليم|error|السرعة|الذاكرة|إيماءات)" | grep -v "الإيماءة:" | sed 's/^/- /' | cut -c1-200
} > notes.md

# نسخة تجريبية: تنزل إذا نجحت كاملة على أحدث أندرويد وعلى 5 إصدارات على الأقل، والباقي ينكتب بصراحة
PASSED=$(cat logs/*.txt 2> /dev/null | grep -c "^سليم: أندرويد [0-9]*: كل الفحوص")
GOOD=no
[ "$TESTED" != success ] || GOOD=yes
if [ "$GOOD" = no ] && [ "$PASSED" -ge 5 ] && grep -q "^سليم: أندرويد 36: كل الفحوص" logs/*.txt; then
  GOOD=yes
  { echo; echo "### ما نجح في الفحص، وأصلحه"
    cat logs/*.txt | grep "^error" | sort -u | sed 's/^/- /' | cut -c1-200; } >> notes.md
fi

# نسخ جربناها ووافق صاحب المشروع تنزل للمستخدمين: تصير إصدار رسمي
make_official() {
for READY in $(cat ci/official.txt 2> /dev/null); do
  # تصير رسمية بنفس اسمها، بدون كلمة تجريبية وبدون رقم البناء
  TITLE=$(gh release view "build-$READY" --json name --jq .name | sed -E 's/ تجريبية$//; s/ \(بناء [0-9]+\)$//')
  gh release edit "build-$READY" --draft=false --prerelease=false --latest --title "${TITLE:-توك اكسس السريع}" || true
done
}

if [ "$BUILT" = success ] && [ "$GOOD" = yes ] && [ "$ALL" = yes ] && [ "$SIGNED" = yes ]; then
  # حزمة قراءة الصور تنرفع مرة وحدة، إلا إذا تغيرت
  KEY=$(unzip -p "$NAME" assets/ocr.txt | head -1)
  gh release view "ocr-$KEY" > /dev/null 2>&1 ||
    gh release create "ocr-$KEY" ocr-*.zip --prerelease --title "حزمة قراءة النص من الصور" \
      --notes "ينزلها توك اكسس لحاله. ما تحتاج تنزلها بنفسك." || exit 1
  gh release create "build-$BUILD" "$NAME" --prerelease --title "توك اكسس السريع $(tr -d '[:space:]' < ci/version.txt) تجريبية" --notes-file notes.md
  DONE=$?
  make_official
  [ "$TESTED" != success ] || exit "$DONE"
fi

make_official
TITLE="فشل البناء $BUILD"
[ "$TESTED" = success ] && TITLE="نجح الفحص $BUILD، ولم تنشر النسخة"
[ "${DONE:-1}" = 0 ] && TITLE="انتشرت النسخة $BUILD، وفيها أخطاء"
{
  echo "البناء: $BUILT، الفحص: $TESTED، موقّعة: ${SIGNED:-لا}، كل الإصدارات: $ALL"
  echo; echo '```'
  cat logs/*.txt 2> /dev/null | grep -E "error:|^سليم: أندرويد [0-9]*: كل" | cut -c1-300 | head -120
  for file in logs/*.txt; do
    [ -f "$file" ] || continue
    # الجوال اللي نجح يكفي منه القياس
    if [ "$ALL" = yes ] && grep -q "كل الفحوص" "$file"; then
      echo "----- $file"; grep -E "^(السرعة|scroll|الذاكرة|عند الفتح|الكتابة|الشريط|محركات|محرك|تثبيت|نقرة|الدوّار|الحاويات|واتساب|كتابة|لوحة|السحب|المفاتيح|التحرير|نص|المربع|اللصق|قفل|تشغيل|التنقل|المنبه|إعدادات|الكلمات|بحث|المكتوب|الدوّار|التنقل|الإجراءات|المزيد|الاستئناف|المشاركة|وصف|حزمة|الزر|الضغط|طريقة|اللوحة|الحرف|صدى|الروابط|العناوين|الأطراف|دليل)" "$file" | cut -c1-600
    else
      echo "----- $file"; grep -vE "^(سليم|scroll|السرعة|total|drwx|-rw|/data|I/|V/|$)" "$file" | tail -200 | cut -c1-420
    fi
  done
  echo '```'
} | head -c 60000 > report.md
gh issue create --title "$TITLE" --body-file report.md
