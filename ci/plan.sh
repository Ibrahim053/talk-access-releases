#!/usr/bin/env bash
# رقم النسخة، والجوالات اللي تنفحص. رسالة الرفع اللي فيها "[أندرويد 22 28]" تفحصها فقط، بدون نشر
set -euo pipefail
ALL_PHONES="21 22 23 24 26 28 29 30 31 33 34 35 36"
ONLY=$(git log -1 --format=%B | grep -o "\[أندرويد [0-9 ]*\]" | tr -dc '0-9 ' || true)
# "[نشر بدون فحص]" لكود انفحص قبل، وتغير فيه رقم النسخة فقط
SAME=$(git log -1 --format=%B | grep -c "\[نشر بدون فحص\]" || true)
[ "$SAME" = 0 ] || ALL_PHONES=0
PHONES=$(echo ${ONLY:-$ALL_PHONES} | tr ' ' ',')
{
  # النسخ القديمة كانت لين 85، والجديدة لازم تكون أكبر
  echo "number=$((GITHUB_RUN_NUMBER + 100))"
  echo "phones=[$PHONES]"
  if [ -z "$ONLY" ]; then echo "all=yes"; else echo "all=no"; fi
} | tee -a "$GITHUB_OUTPUT"
