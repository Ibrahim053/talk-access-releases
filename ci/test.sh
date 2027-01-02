#!/usr/bin/env bash
# يفحص المحرك الجديد على جوال افتراضي: test.sh ملف.apk إصدار
set -uo pipefail
APK="$1"
API="$2"
if [ "$API" = 0 ]; then
  echo "معلومة: ما انفحصت من جديد. الكود نفسه انفحص في نسخة قبلها، والنتيجة مكتوبة فوق"
  exit 0
fi
PKG=com.talkaccess.reader
LAB=com.talkaccess.lab
SERVICE="$PKG/$PKG.ReaderService"
# الفحص في جزأين، لأن الملف كبير على الرفع
cat ci/gestures/1.py ci/gestures/3.py ci/gestures/2.py > ci/gestures.py
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
BAD=0
# مساحة للجوال الافتراضي
sudo rm -rf "$ANDROID_HOME/ndk" /usr/share/dotnet /opt/ghc /usr/local/.ghcup /usr/share/swift
sudo chmod 666 /dev/kvm
(yes || true) | sdkmanager --licenses > /dev/null
stop_phone() {
  adb emu kill > /dev/null 2>&1
  for _ in $(seq 30); do pgrep -f qemu-system > /dev/null || break; sleep 1; done
}

start_phone() {
  local image="system-images;android-$1;google_apis;x86_64"
  sdkmanager "platform-tools" "emulator" "$image" > /dev/null || return 1
  echo no | avdmanager create avd -f -n test -k "$image" -d pixel_5 > /dev/null || return 1
  sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/test.avd/config.ini"
  echo "disk.dataPartition.size=3G" >> "$ANDROID_AVD_HOME/test.avd/config.ini"
  emulator -avd test -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect \
    -memory 3072 > emulator.log 2>&1 &
  timeout 600 adb wait-for-device shell \
    'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done' \
    || { echo "الجوال الافتراضي $1 ما اشتغل"; tail -20 emulator.log; return 1; }
  sleep 15
  # بدون هذا تنطفي الشاشة في الانتظار الطويل، واللمس ما يوصل
  adb shell svc power stayon true
  adb shell settings put system screen_off_timeout 1800000
}

trap stop_phone EXIT

diagnose() {
  adb shell dumpsys accessibility | head -30 | cut -c1-300
  adb shell dumpsys window | grep "mCurrentFocus\|mFocusedApp"
  adb logcat -d | grep -i "talkaccess\|AndroidRuntime\|AccessibilityManagerService\|dalvikvm\|VerifyError\|art  " | tail -60 | cut -c1-300
}

bound() {
  # بعد التحديث ينسى أندرويد 8 اسم القارئ في هذا التقرير، فنسأل عن الارتباط نفسه بعد
  adb shell dumpsys accessibility | grep -i "bound services\|Service\[" | grep -q "توك\|Talk Access" ||
    adb shell dumpsys activity services $PKG | grep -q "ConnectionRecord.*ReaderService"
}

check() {
  local pid
  # الأجهزة القديمة ما فيها pidof، وبعضها ما يعرف ps -A
  pid=$(adb shell "ps -A; ps" 2> /dev/null | grep -F "$PKG" | head -1)
  # بعد التحديث يرجع أندرويد يربطه خلال ثواني
  for _ in 1 2 3 4 5 6; do bound && break; sleep 4; done
  if ! bound; then
    echo "error: $1: أندرويد ما ربط القارئ"; BAD=1; diagnose
  fi
  # الفحص نفسه يمسح السجل، فالخطأ ينقرأ من الملف اللي يكتبه القارئ
  local saved=/data/user_de/0/$PKG/files/error.txt
  [ "$API" -ge 24 ] || saved=/data/data/$PKG/files/error.txt
  if [ "$(adb shell "[ -s $saved ] && echo yes" | tr -d '\r')" = yes ]; then
    echo "error: $1: القارئ وقف ورجع"; adb shell "cat $saved" | head -40; adb shell "rm $saved"; BAD=1
  fi
  local died
  died=$(adb logcat -b events -d 2> /dev/null | grep -E "am_(crash|anr|kill|proc_died|wtf)" | grep "$PKG" | tail -5)
  if [ -n "$died" ] && [ "$died" != "${DIED:-}" ]; then
    echo "معلومة: $1: أندرويد سكّر القارئ:"; echo "$died" | cut -c1-300; DIED="$died"
    if echo "$died" | grep -q am_anr; then
      # وين كان واقف كل خيط لما تجمد
      echo "error: $1: القارئ تجمد"; BAD=1
      adb shell 'cat $(ls -t /data/anr/* | head -1)' | awk -v p="Cmd line: $PKG" '
        index($0, "Cmd line:") { on = index($0, p) > 0 }
        on && /^"(main|engine|voice|voice2)"/ { show = 1; n = 0 }
        /^$/ { show = 0 }
        on && show && n++ < 32' | grep -v "^  |" | cut -c1-170 | head -90
    fi
  fi
  if [ -z "$pid" ]; then echo "error: $1: القارئ مو شغال"; BAD=1; fi
  if adb logcat -d -s TalkAccessCrash | grep -qE "skipped|closing"; then
    echo "error: $1: خطأ داخل القارئ"; adb logcat -d -s TalkAccessCrash | head -50; BAD=1
  elif adb logcat -d | grep -q "ANR in $PKG"; then
    echo "error: $1: تجمد"; adb logcat -d | grep -A4 "ANR in $PKG" | head; BAD=1
  else
    echo "سليم: $1"
  fi
}

# الاتصال بالجوال ينقطع لحظات بعد adb root
steady() {
  local good=0
  for _ in $(seq 60); do
    if adb shell true 2> /dev/null; then good=$((good + 1)); else good=0; adb wait-for-device; fi
    [ "$good" -lt 5 ] || return 0
    sleep 1
  done
}

serve_update() {
  local now
  now=$(adb shell dumpsys package $PKG | grep -m1 -o "versionCode=[0-9]*" | cut -d= -f2)
  mkdir -p served; cp next.apk ocr-*.zip served/
  cat > served/releases.json <<J
[{"tag_name": "build-$((now + 1))", "name": "توك اكسس السريع 9.9 تجريبية", "draft": false, "prerelease": false, "body": "## جديد\n- سطر عربي\n<!-- en -->\n## New\n- A line of news\n\n### نتيجة\n- hidden", "assets": [{"name": "next.apk",
  "browser_download_url": "http://10.0.2.2:8765/next.apk", "size": $(stat -c %s next.apk)}]}]
J
  (cd served && exec python3 -m http.server 8765) > server.log 2>&1 &
  SERVER=$!
}

# بعد إعادة التشغيل وقبل فتح القفل: لازم القارئ يتكلم، وإلا ما يقدر أحد يكتب الرقم
locked_start() {
  local api="$1"
  adb shell setprop persist.log.tag.TalkAccessSpeech VERBOSE
  adb shell locksettings set-pin 1234
  adb reboot; sleep 10
  timeout 400 adb wait-for-device shell \
    'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
  sleep 40; adb root > /dev/null; sleep 5; adb wait-for-device; steady
  echo "القفل: $(adb shell dumpsys user | grep -m1 -oE 'RUNNING_[A-Z]+')"
  timeout 600 python3 -I ci/gestures.py "أندرويد $api" locked $2 || BAD=1
  check "أندرويد $api: قبل فتح القفل"
  adb shell locksettings clear --old 1234
}

put_screens() {
  # شاشات الفحص في تطبيق الفحص lab.apk، مو في القارئ. والجوال الافتراضي يسمح للجذر يكتب فيه
  local home=/data/data/$LAB owner
  adb install -r lab.apk > /dev/null || { echo "error: تطبيق الفحص ما تثبت"; return; }
  rm -rf ext
  mkdir -p ext/tools/web ext/tools/form ext/tools/finger ext/tools/pages ext/tools/keys ext/tools/names ext/tools/burst ext/tools/spell ext/tools/posts ext/tools/story
  (cd ext && python3 - <<'P'
import struct, wave, zipfile
with wave.open("click.wav", "wb") as f:
    f.setnchannels(1); f.setsampwidth(2); f.setframerate(44100)
    f.writeframes(b"".join(struct.pack("<h", (i % 40) * 200) for i in range(3000)))
with zipfile.ZipFile("pack.zip", "w") as z:
    z.write("click.wav", "my sounds/Click.wav")
    z.writestr("other.wav", b"x")
    z.writestr("../../evil.wav", b"x")
with zipfile.ZipFile("jieshuo.spk", "w") as z:
    for name in ("focus1", "focus3", "focus4", "beep", "click"):
        z.write("click.wav", name + ".wav")
P
  )
  mkdir -p ext/tools/feed ext/tools/tweets ext/tools/ticking ext/tools/long
  cat > ext/tools/ticking/main.lua <<'L'
import "android.widget.*"
import "android.os.Handler"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local count = TextView(activity)
count.setText("price 1")
rows.addView(count)
for i = 1, 4 do
  local row = TextView(activity)
  row.setText("quiet row " .. i)
  rows.addView(row)
end
activity.setTitle("ticking")
activity.setContentView(rows)
local n = 1
local function tick()
  n = n + 1
  count.setText("price " .. n)
  task(6000, tick)
end
task(6000, tick)
L
  cat > ext/tools/long/main.lua <<'L'
import "android.widget.*"
local lines = {}
for i = 1, 150 do lines[i] = "line " .. i .. " of the story" end
local list = ListView(activity)
list.setAdapter(ArrayAdapter(activity, 17367043, lines))
activity.setTitle("long")
activity.setContentView(list)
L
  cat > ext/tools/feed/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local wide = activity.getResources().getDisplayMetrics().widthPixels
local function press() end
local function button(title)
  local it = Button(activity)
  it.setText(title)
  it.setAllCaps(false)
  it.setMaxWidth(math.floor(wide * 0.3))
  it.onClick = press
  return it
end
for _, name in ipairs({"sara", "omar", "lina"}) do
  local head = LinearLayout(activity)
  local face = ImageView(activity)
  face.setImageResource(17301651)
  face.setContentDescription("Profile picture of " .. name)
  face.onClick = press
  head.addView(face)
  head.addView(button(name))
  head.addView(button("More actions for this post"))
  rows.addView(head)
  local photo = ImageView(activity)
  photo.setImageResource(17301651)
  photo.setContentDescription("Photo by " .. name .. " on December 31 2026")
  photo.setMinimumHeight(400)
  photo.setMinimumWidth(wide)
  photo.onClick = press
  rows.addView(photo)
  rows.addView(button("View tagged people"))
  local bar = LinearLayout(activity)
  for _, title in ipairs({"Like", "Comment", "Add to saved"}) do bar.addView(button(title)) end
  rows.addView(bar)
  local caption = TextView(activity)
  caption.setText("The caption of " .. name .. " tells about a day at the sea with the whole family and the dog.")
  rows.addView(caption)
end
local scroll = ScrollView(activity)
scroll.addView(rows)
activity.setTitle("feed")
activity.setContentView(scroll)
L
  cat > ext/tools/tweets/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local wide = activity.getResources().getDisplayMetrics().widthPixels
for _, name in ipairs({"one", "two", "three", "four"}) do
  local row = LinearLayout(activity)
  row.setOrientation(1)
  row.setContentDescription("The tweet of " .. name .. ", this morning, 4 likes")
  row.onClick = function() end
  local photo = ImageView(activity)
  photo.setImageResource(17301651)
  photo.setContentDescription("Image " .. name)
  photo.setMinimumHeight(250)
  photo.setMinimumWidth(wide)
  photo.onClick = function() end
  row.addView(photo)
  rows.addView(row)
end
local scroll = ScrollView(activity)
scroll.addView(rows)
activity.setTitle("tweets")
activity.setContentView(scroll)
L
  cat > ext/tools/posts/main.lua <<'L'
import "android.widget.*"
import "android.text.Html"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local story = TextView(activity)
local answer = TextView(activity)
answer.setText("no answer")
for i, name in ipairs({"one", "two", "three"}) do
  local row = LinearLayout(activity)
  row.setOrientation(1)
  local text = TextView(activity)
  text.setText("Comment " .. name .. " from somebody who likes to write a little more than others")
  row.addView(text)
  local bar = LinearLayout(activity)
  for _, title in ipairs({"Like", "Reply"}) do
    local button = Button(activity)
    button.setText(title)
    button.setAllCaps(false)
    button.onClick = function() answer.setText("pressed " .. title .. " " .. i) end
    bar.addView(button)
  end
  row.addView(bar)
  rows.addView(row)
end
local caption = TextView(activity)
caption.setText(Html.fromHtml("A long caption that is cut here... <a href='https://example.com/'>more</a>"))
rows.addView(caption)
local two = TextView(activity)
two.setText(Html.fromHtml("Two links here: <a href='https://example.com/1'>first page</a> and <a href='https://example.com/2'>second page</a>"))
rows.addView(two)
local title = TextView(activity)
title.setText("Part of the page")
title.setTextSize(26)
rows.addView(title)
rows.addView(answer)
story.setText("The long story begins here. " .. string.rep("Then one more thing happens and somebody tells about it. ", 45))
rows.addView(story)
local scroll = ScrollView(activity)
scroll.addView(rows)
activity.setTitle("posts")
activity.setContentView(scroll)
L
  cat > ext/tools/story/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local message = LinearLayout(activity)
message.setOrientation(1)
message.onClick = function(view) view.announceForAccessibility("message pressed") end
for _, part in ipairs({"Sara", "Hello my friend. We meet tomorrow at the old station near the river, and then we walk to the market together. Bring the blue book please.", "9:41"}) do
  local text = TextView(activity)
  text.setText(part)
  text.setTextSize(20)
  message.addView(text)
end
rows.addView(message)
local box = EditText(activity)
box.setText("first line here\nsecond line there\nthird one")
box.setTextSize(20)
rows.addView(box)
local picture = ImageView(activity)
picture.setImageResource(17301651)
picture.setContentDescription("small picture")
picture.setMinimumHeight(200)
rows.addView(picture)
activity.setTitle("story")
activity.setContentView(rows)
L
  cat > ext/tools/spell/main.lua <<'L'
import "android.widget.*"
local box = EditText(activity)
box.setText("the wrold is big")
box.setShowSoftInputOnFocus(false)
activity.setTitle("spell")
activity.setContentView(box)
L
  cat > ext/tools/burst/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local box = EditText(activity)
box.setText("word")
box.setShowSoftInputOnFocus(false)
rows.addView(box)
box.requestFocus()
local function add(name, press)
  local button = Button(activity)
  button.setText(name)
  button.onClick = function()
    -- Android tells about the text only while the box has the focus.
    box.requestFocus()
    press()
  end
  rows.addView(button)
end
-- Some keyboards take the whole word away for each letter and write it again.
add("again", function()
  local old = tostring(box.getText())
  box.getText().clear()
  box.getText().append(old .. "x")
end)
add("correct", function() box.getText().replace(0, box.length(), "words ") end)
add("remove", function() box.getText().delete(box.length() - 1, box.length()) end)
activity.setTitle("burst")
activity.setContentView(rows)
L
  cat > ext/tools/names/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local button = ImageButton(activity)
button.setMinimumHeight(300)
button.setTooltipText("tip name")
button.onClick = function(view) view.announceForAccessibility("pressed") end
button.onLongClick = function(view) holds = (holds or 0) + 1 view.announceForAccessibility("held " .. holds) return true end
rows.addView(button)
local row = LinearLayout(activity)
row.onLongClick = function(view) view.announceForAccessibility("row is held") return true end
local inside = Button(activity)
inside.setText("inside")
inside.setHeight(300)
inside.onClick = function(view) view.announceForAccessibility("inside pressed") end
row.addView(inside)
rows.addView(row)
activity.setTitle("names")
activity.setContentView(rows)
L
  cat > ext/tools/pages/main.lua <<'L'
import "android.widget.*"
local function page(names, press)
  local rows = LinearLayout(activity)
  rows.setOrientation(1)
  for i, name in ipairs(names) do
    local item = press and Button(activity) or TextView(activity)
    item.setText(name)
    item.setHeight(300)
    if press then
      item.onClick = press
    end
    rows.addView(item)
  end
  activity.setContentView(rows)
end
activity.setTitle("pages")
page({"first button", "open it"}, function()
  page({"second page", "below"})
end)
L
  mkdir -p ext/tools/writing
  cat > ext/tools/writing/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local box = EditText(activity)
box.setInputType(131073)
box.setText("one two three\nfour five six\nend")
box.setShowSoftInputOnFocus(false)
rows.addView(box)
local under = Button(activity)
under.setText("under the box")
rows.addView(under)
activity.setTitle("writing")
activity.setContentView(rows)
box.requestFocus()
L
  cat > ext/tools/keys/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local box = EditText(activity)
box.setText("typed ")
box.setShowSoftInputOnFocus(false)
box.requestFocus()
rows.addView(box)
local screen = activity.getResources().getDisplayMetrics()
local keys = GridLayout(activity)
keys.setColumnCount(10)
for letter in ("qwertyuiopasdfghjklzxcvbnm"):gmatch(".") do
  local key = Button(activity)
  key.setText(letter)
  key.setAllCaps(false)
  key.setMinWidth(0)
  key.setMinimumWidth(0)
  key.setWidth(math.floor(screen.widthPixels / 10))
  key.setHeight(math.floor(screen.heightPixels * 0.28))
  key.onHover = function(view, event)
    if event.getAction() == 10 then
      box.append(letter)
    end
    return false
  end
  keys.addView(key)
end
rows.addView(keys)
activity.setTitle("keys")
activity.setContentView(rows)
L
  cat > ext/tools/finger/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local half = math.floor(activity.getResources().getDisplayMetrics().heightPixels * 0.42)
local feel = TextView(activity)
feel.setText("feel me")
feel.setHeight(half)
feel.onTouch = function(view, event)
  local action = event.getAction()
  if action == 0 then
    view.announceForAccessibility("finger down")
  elseif action ~= 2 then
    view.announceForAccessibility("finger up " .. action)
  end
  return true
end
local key = TextView(activity)
key.setText("lift key")
key.setHeight(half)
key.onHover = function(view, event)
  if event.getAction() ~= 7 then
    view.announceForAccessibility(event.getAction() == 10 and "typed" or "found")
  end
  return false
end
rows.addView(feel)
rows.addView(key)
activity.setTitle("finger")
activity.setContentView(rows)
L
  cat > ext/tools/form/main.lua <<'L'
import "android.widget.*"
local rows = LinearLayout(activity)
rows.setOrientation(1)
local first = TextView(activity)
first.setText("Ali came. He sat down.\nThe last line")
local picture = ImageButton(activity)
picture.setImageResource(17301533)
local box = EditText(activity)
box.setText("one two three")
local tall = activity.getResources().getDisplayMetrics().heightPixels
first.setHeight(math.floor(tall * 0.15))
picture.setMinimumHeight(math.floor(tall * 0.3))
rows.addView(first)
rows.addView(picture)
rows.addView(box)
activity.setTitle("form")
activity.setContentView(rows)
L
  cat > ext/tools/web/main.lua <<'L'
import "android.webkit.WebView"
local page = "<h1>Cities</h1><p>About some cities.</p><h2>Numbers</h2>" ..
  "<table border=1><tr><th scope=col>City</th><th scope=col>People</th><th scope=col>Area</th></tr>" ..
  "<tr><td>Riyadh</td><td>7 million</td><td>large</td></tr>" ..
  "<tr><td>Abha</td><td>1 million</td><td>small</td></tr></table>" ..
  string.rep("<p>A long text that fills the page.</p>", 60) ..
  "<h2>Far away</h2><p><a href='#x'>Last link</a></p>"
local view = WebView(activity)
view.loadDataWithBaseURL("https://example.com/", page, "text/html", "UTF-8", nil)
activity.setTitle("page")
activity.setContentView(view)
L
  adb shell mkdir -p "$home/files"
  adb push ext/tools "$home/files/" > /dev/null
  # أندرويد 14 غيّر الاسم في هذا التقرير
  owner=$(adb shell "dumpsys package $LAB" | grep -m1 -oE "(userId|appId)=[0-9]+" | cut -d= -f2)
  [ -n "$owner" ] || echo "ما انعرف رقم التطبيق"
  adb shell "chown -R $owner:$owner $home/files; chmod -R 700 $home/files; chcon -R \$(ls -Zd $home | tr ' ' '\n' | grep -m1 :object_r:) $home/files"
  adb shell "ls $home/files/tools" | tr '\n' ' '
}

# آخر نسخة تجريبية من تطبيق واتساب اكسس حق المستخدم، من صفحته العامة
put_whatsapp() {
  local url
  url=$(curl -sfL "https://api.github.com/repos/Ibrahim053/whatsapp-access-releases/releases?per_page=100" \
    | jq -r '[.[] | select(.tag_name | startswith("beta-"))] | sort_by(.published_at) | reverse
      | [.[].assets[] | select(.name | endswith(".apk")) | .browser_download_url][0] // empty')
  [ -n "$url" ] && curl -sfL -o whatsapp.apk "$url" && adb install -g whatsapp.apk > whatsapp.txt 2>&1 \
    || { echo "معلومة: واتساب اكسس ما تثبت: $url $(tail -c 200 whatsapp.txt 2> /dev/null)"; return 1; }
}

test_on() {
  local api="$1" several=""
  [ "$api" -ge 30 ] && several=several
  [ "$api" -lt 30 ] && several=straight
  [ "$api" -lt 24 ] && several="straight old"
  adb root > /dev/null; sleep 5; adb wait-for-device
  steady
  adb install "$APK" || { sleep 30; adb install "$APK"; } || { echo "error: أندرويد $api: التثبيت"; BAD=1; return; }
  # النظام نفسه يتأخر في الجوال البطيء، ونافذته تغطي الشاشة
  adb shell settings put global hide_error_dialogs 1
  sleep 60
  adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
  adb shell dumpsys window | grep mCurrentFocus | grep -q "Not Responding" && { adb reboot; adb wait-for-device; sleep 90; adb root > /dev/null; sleep 5; adb wait-for-device; }
  adb shell setprop log.tag.TalkAccessSpeech VERBOSE
  # The question about notifications would lie over the checks.
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2> /dev/null
  # The checks look for items in circles. The users get the end of the screen as an end.
  adb shell setprop log.tag.TalkAccessWrap VERBOSE
  adb logcat -G 4M
  adb logcat -c
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 3
  adb shell settings put secure enabled_accessibility_services $SERVICE
  adb shell settings put secure accessibility_enabled 1
  sleep 12
  check "أندرويد $api: التشغيل"
  if [ -z "$(adb shell pidof $PKG)" ]; then
    # بدون القارئ ما فيه شي ينفحص
    adb logcat -b crash -d | tail -40
    return
  fi
  steady
  # "[جزء form more]" في رسالة الرفع: هذي الأجزاء بس، لفحص سريع
  local part parts
  parts=$(git log -1 --format=%B | grep -o "\[جزء [a-z ]*\]" | tr -dc 'a-z ')
  if [ -n "$parts" ]; then
    put_screens
    [[ " $parts " != *" apple "* && " $parts " != *" update "* ]] || serve_update
    adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow > /dev/null 2>&1
    adb shell settings put global package_verifier_enable 0
    for part in $parts; do
      timeout 1500 python3 -I ci/gestures.py "أندرويد $api" $part $several || BAD=1
    done
    check "أندرويد $api: $parts"
    return
  fi
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" walk $several || BAD=1
  check "أندرويد $api: المشي"
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" engine $several || BAD=1
  check "أندرويد $api: الإيماءات"
  # من أندرويد 7 إلى 9 ما تقدر الأداة ترسم إيماءة فيها زاوية
  if [ "$api" -lt 24 ] || [ "$api" -ge 29 ]; then
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" menu $several || BAD=1
    check "أندرويد $api: القائمة والحافظة"
  fi
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" own $several || BAD=1
  check "أندرويد $api: تغيير الإيماءات"
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" second $several || BAD=1
  check "أندرويد $api: الصوت الثاني"
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" words $several || BAD=1
  check "أندرويد $api: القاموس"
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" details $several || BAD=1
  check "أندرويد $api: تفاصيل النطق"
  if [ "$api" -ge 30 ]; then
    adb shell pm grant $PKG android.permission.ANSWER_PHONE_CALLS 2> /dev/null
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" call $several || BAD=1
    check "أندرويد $api: المكالمات والستارة"
    timeout 1500 python3 -I ci/gestures.py "أندرويد $api" more $several || BAD=1
    check "أندرويد $api: المؤقت والسجل والحفظ"
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" last $several || BAD=1
    check "أندرويد $api: التدريب واللمس المباشر"
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" braille $several || BAD=1
    check "أندرويد $api: لوحة برايل"
  fi
  if [ "$api" -lt 24 ] || [ "$api" -ge 29 ]; then
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" voice $several || BAD=1
    check "أندرويد $api: المساعد الصوتي"
    put_screens
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" typing $several || BAD=1
    check "أندرويد $api: الكتابة والتدوير"
    if [ "$api" -ge 33 ]; then
      timeout 900 python3 -I ci/gestures.py "أندرويد $api" iphone $several || BAD=1
      check "أندرويد $api: مزايا الآيفون"
      timeout 1200 python3 -I ci/gestures.py "أندرويد $api" notes $several || BAD=1
      check "أندرويد $api: ملاحظات المستخدمين"
      serve_update
      timeout 1500 python3 -I ci/gestures.py "أندرويد $api" apple $several || BAD=1
      timeout 1500 python3 -I ci/gestures.py "أندرويد $api" users $several || BAD=1
      timeout 600 python3 -I ci/gestures.py "أندرويد $api" board $several || BAD=1
      kill "$SERVER" 2> /dev/null
      check "أندرويد $api: دليل فويس أوفر"
    fi
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" form $several || BAD=1
    check "أندرويد $api: التسمية والتحديد"
    if [ "$api" -ge 30 ]; then
      timeout 900 python3 -I ci/gestures.py "أندرويد $api" web $several || BAD=1
      check "أندرويد $api: صفحات الإنترنت"
    fi
    if [ "$api" -ge 31 ] && put_whatsapp; then
      timeout 600 python3 -I ci/gestures.py "أندرويد $api" whatsapp $several || BAD=1
      check "أندرويد $api: واتساب اكسس"
    fi
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" translate $several || BAD=1
    check "أندرويد $api: الترجمة"
  fi
  # التحديث من داخل التطبيق، من جهاز الفحص بدل الإنترنت
  serve_update
  if [ "$api" -ge 30 ]; then
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" ocr $several || BAD=1
    check "أندرويد $api: قراءة الصور"
  fi
  adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow > /dev/null 2>&1
  adb shell settings put secure install_non_market_apps 1
  adb shell settings put global package_verifier_enable 0
  timeout 900 python3 -I ci/gestures.py "أندرويد $api" update $several || BAD=1
  kill "$SERVER" 2> /dev/null
  check "أندرويد $api: التحديث"
  if [ "$api" -ge 30 ]; then
    timeout 900 python3 -I ci/gestures.py "أندرويد $api" work || BAD=1
    check "أندرويد $api: الإجراءات والتمرير"
    adb logcat -c
    adb shell am start -W -a android.settings.SETTINGS > /dev/null; sleep 3
    timeout 900 python3 -I ci/gestures.py stress
    case $? in
      0) ;;
      3)
        # نظام أندرويد نفسه انهار. القارئ لازم يرجع يشتغل بعده، وننتظره
        echo "معلومة: أندرويد $api: النظام أعاد تشغيل نفسه في اللمس العشوائي"
        sleep 75; adb wait-for-device; steady; adb logcat -c
        adb shell am start -W -a android.settings.SETTINGS > /dev/null; sleep 5 ;;
      *) BAD=1 ;;
    esac
    check "أندرويد $api: اللمس العشوائي"
  fi
  [ "$api" -ge 30 ] && locked_start "$api" "$several"
  echo "الذاكرة: أندرويد $api: $(adb shell dumpsys meminfo $PKG | grep -m1 'TOTAL' | tr -s ' ')"
}

if start_phone "$API" || { stop_phone; sleep 10; start_phone "$API"; }; then test_on "$API"; else echo "error: ما اشتغل جوال أندرويد $API"; BAD=1; fi
[ "$BAD" = 0 ] || exit 1
echo "سليم: أندرويد $API: كل الفحوص"
