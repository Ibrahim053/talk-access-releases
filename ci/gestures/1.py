"""Draws real gestures on the touch screen of the emulator and checks what the reader does.

The events go to the kernel device, so they take the same way as real fingers.
"""
import math
import os
import random
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import time

EV_SYN, EV_KEY, EV_ABS = 0, 1, 3
SLOT, X, Y, TRACK, PRESSURE, TOUCH = 0x2F, 0x35, 0x36, 0x39, 0x3A, 0x14A


def adb(*args, **kwargs):
    if args[:2] == ("logcat", "-d"):
        # Android 5 writes its log in another form when nobody asks for one.
        args = args[:2] + ("-v", "tag") + args[2:]
    try:
        return subprocess.run(
            ["adb", *args], capture_output=True, text=True, timeout=60, **kwargs).stdout
    except subprocess.TimeoutExpired:
        print("ما رد الجوال:", " ".join(args)[:100], flush=True)
        return ""


def find_screen():
    device, best = None, None
    for line in adb("shell", "getevent", "-p").splitlines():
        found = re.search(r"add device \d+: (\S+)", line)
        if found:
            device = found[1]
        found = re.search(r"\b0035\s+: value .*max (\d+)", line)
        if found and device:
            name = int(re.search(r"\d+", device)[0])
            # The first multi-touch device belongs to the main display.
            if best is None or name < best[0]:
                best = (name, device, int(found[1]))
    return best and best[1:]


screen = None
for _ in range(5):
    screen = find_screen()
    if screen:
        break
    time.sleep(5)
if not screen:
    sys.exit("error: ما لقيت شاشة اللمس")
DEVICE, MAX = screen
track = [100]


def event(kind, code, value):
    return struct.pack("<qqHHi", 0, 0, kind, code, value)


def frame(points, state):
    """state: down, move or up. Points are parts of the screen."""
    data = b""
    for slot, (x, y) in enumerate(points):
        data += event(EV_ABS, SLOT, slot)
        if state == "up":
            data += event(EV_ABS, TRACK, -1)
            continue
        if state == "down":
            track[0] += 1
            data += event(EV_ABS, TRACK, track[0])
        data += event(EV_ABS, X, int(x * MAX)) + event(EV_ABS, Y, int(y * MAX))
        data += event(EV_ABS, PRESSURE, 0x400)
    if state != "move":
        data += event(EV_KEY, TOUCH, int(state == "down"))
    return data + event(EV_SYN, 0, 0)


def fingers(count, x=0.5, y=0.5):
    return [(x + (i - (count - 1) / 2) * 0.13, y) for i in range(count)]


def tap(count, times=1, hold=False):
    steps = []
    for i in range(times):
        last = hold and i == times - 1
        steps += [(frame(fingers(count), "down"), 1.4 if last else 0.02)]
        steps += [(frame(fingers(count), "up"), 0.04)]
    return steps


def from_edge(right):
    """A swipe that begins at the edge of the screen."""
    x, step = (0.985, -0.05) if right else (0.015, 0.05)
    steps = [(frame(fingers(1, x, 0.5), "down"), 0)]
    for i in range(1, 9, 2):
        steps.append((frame(fingers(1, x + step * i, 0.5), "move") +
                      frame(fingers(1, x + step * (i + 1), 0.5), "move"), 0))
    return steps + [(frame(fingers(1, x + step * 8, 0.5), "up"), 0)]


def turn(degrees):
    """Two fingers turn like on a dial."""
    def places(part):
        angle = math.radians(20 + degrees * part)
        # The screen is about twice as high as it is wide.
        x, y = 0.25 * math.cos(angle), 0.115 * math.sin(angle)
        return [(0.5 - x, 0.5 - y), (0.5 + x, 0.5 + y)]
    steps = [(frame(places(0), "down"), 0.02)]
    steps += [(frame(places(i / 12), "move"), 0.01) for i in range(1, 13)]
    return steps + [(frame(places(1), "up"), 0)]


def rub():
    """Two fingers go to and fro. In few steps, because each one takes long on a slow phone."""
    steps = [(frame(fingers(2, 0.35), "down"), 0)]
    for start, step in ((0.35, 0.1), (0.65, -0.1), (0.35, 0.1)):
        steps.append((b"".join(frame(fingers(2, start + step * i), "move") for i in (1, 2, 3)), 0.03))
    return steps + [(frame(fingers(2, 0.65), "up"), 0)]


def from_bottom(way, slow=0.01):
    steps = [(frame([(0.5, 0.998)], "down"), 0.01)]
    steps += [(frame([(0.5, 0.998 - way * i / 10)], "move"), slow) for i in range(1, 11)]
    return steps + [(frame([(0.5, 0.998 - way)], "up"), 0)]


def swipe(count, *moves):
    x, y = 0.5 - sum(m[0] for m in moves) / 2, 0.5 - sum(m[1] for m in moves) / 2
    if len(moves) > 1:
        x, y = 0.5, 0.5
    # Every write starts a process on a slow phone, so a swipe with one finger, which must cover
    # the first centimeter in a short time, writes its frames in pairs and without pauses.
    fast = count == 1
    steps = [(frame(fingers(count, x, y), "down"), 0 if fast else 0.01)]
    for dx, dy in moves:
        for i in range(1, 9):
            steps.append((frame(fingers(count, x + dx * i / 8, y + dy * i / 8), "move"), 0 if fast else 0.008))
        x, y = x + dx, y + dy
    if fast:
        steps = steps[:1] + [(steps[i][0] + steps[i + 1][0], 0) for i in range(1, len(steps), 2)]
    return steps + [(frame(fingers(count, x, y), "up"), 0)]


R, L, U, D = (0.35, 0), (-0.35, 0), (0, -0.25), (0, 0.25)
ONE_FINGER = [
    ("إصبع لليمين", swipe(1, R), "NEXT"),
    ("إصبع لليسار", swipe(1, L), "PREVIOUS"),
    ("إصبع لليسار ثم لليمين", swipe(1, L, R), "OVERVIEW"),
    ("إصبع لليمين ثم لليسار", swipe(1, R, L), "BACK"),
    ("إصبع لفوق ثم لتحت", swipe(1, U, D), "FIRST_IN_SCREEN"),
    ("إصبع لتحت ثم لفوق", swipe(1, D, U), "LAST_IN_SCREEN"),
    ("إصبع لليسار ثم لفوق", swipe(1, L, U), "NOTIFICATIONS"),
    ("إصبع لليمين ثم لليسار (2)", swipe(1, R, L), "BACK"),
    ("إصبع لليسار ثم لتحت", swipe(1, L, D), "TA_CHARACTERS"),
    ("إصبع لليسار ثم لتحت (2)", swipe(1, L, D), "TA_CHARACTERS"),
    ("إصبع لليمين ثم لفوق", swipe(1, R, U), "READ_FROM_CURRENT"),
    ("إصبع لليمين ثم لتحت", swipe(1, R, D), "TA_SCREEN_LIST"),
    ("إصبع لليمين ثم لليسار (3)", swipe(1, R, L), "BACK"),
    ("إصبع لفوق ثم لليسار", swipe(1, U, L), "TA_EXTENSIONS"),
    ("إصبع لليمين ثم لليسار (4)", swipe(1, R, L), "BACK"),
    ("إصبع لفوق ثم لليمين", swipe(1, U, R), "TA_OPERATIONS"),
    ("إصبع لليمين ثم لليسار (5)", swipe(1, R, L), "BACK"),
    ("إصبع لتحت ثم لليمين", swipe(1, D, R), "TA_MENU"),
    ("إصبع لليمين ثم لليسار (6)", swipe(1, R, L), "BACK"),
    ("إصبع لتحت ثم لليسار", swipe(1, D, L), "TA_ASSISTANT"),
    ("إصبع لليمين ثم لليسار (7)", swipe(1, R, L), "BACK"),
    ("إصبع لفوق", swipe(1, U), "SELECTED_SETTING_PREVIOUS_ACTION"),
    ("إصبع لتحت", swipe(1, D), "SELECTED_SETTING_NEXT_ACTION"),
]
TESTS = ONE_FINGER + [
    ("إصبعين نقرة", tap(2), "PERFORM_CLICK_ACTION"),
    ("إصبعين 3 نقرات", tap(2, 3), "TA_STATUS"),
    ("3 أصابع نقرة", tap(3), "TALKBACK_BREAKOUT"),
    ("3 أصابع نقرتين", tap(3, 2), "READ_FROM_CURRENT"),
    ("3 أصابع لفوق", swipe(3, U), "HOME"),
    ("3 أصابع لتحت", swipe(3, D), "NOTIFICATIONS"),
    ("3 أصابع لليسار", swipe(3, L), "OVERVIEW"),
    ("3 أصابع لليمين", swipe(3, R), "QUICK_SETTINGS"),
    ("3 أصابع نقرة مع تثبيت", tap(3, 1, True), "TA_COPY_ITEM"),
    ("3 أصابع 3 نقرات مع تثبيت", tap(3, 3, True), "TA_CLIPBOARD"),
    ("إصبعين 3 نقرات مع تثبيت", tap(2, 3, True), "TA_APPEND_COPY"),
    ("4 أصابع لفوق", swipe(4, U), "FIRST_IN_SCREEN"),
    ("4 أصابع لتحت", swipe(4, D), "LAST_IN_SCREEN"),
    ("4 أصابع لليسار", swipe(4, L), "SELECT_NEXT_SETTING"),
    ("4 أصابع لليمين", swipe(4, R), "PERFORM_CLICK_ACTION"),
    ("4 أصابع نقرة", tap(4), "PAUSE_FEEDBACK"),
    ("4 أصابع نقرتين", tap(4, 2), "READ_FROM_TOP"),
]


def draw(steps):
    """The frames go to the phone as files, and a script there writes them in time."""
    folder = tempfile.mkdtemp()
    # Android 5 measures the speed of the finger, so a swipe must not end in the same moment. Its
    # sleep knows only whole seconds, so the script counts for some milliseconds.
    slow = "i=0; while [ $i -lt 3000 ]; do i=$((i+1)); done\n" if "old" in sys.argv else ""
    script = "exec 3>" + DEVICE + " || exit 1\ncd /data/local/tmp/gesture\nstart=$(date +%s%N)\n"
    for i, (data, pause) in enumerate(steps):
        with open(os.path.join(folder, "f%d" % i), "wb") as file:
            file.write(data)
        script += "cat f%d >&3\n" % i + slow
        if pause:
            script += "sleep %.3f\n" % pause
    # Old phones have no nanoseconds.
    script += "case $start in *N) echo 0;; *) echo $((($(date +%s%N) - start) / 1000000));; esac\n"
    with open(os.path.join(folder, "run.sh"), "w") as file:
        file.write(script)
    adb("shell", "rm", "-rf", "/data/local/tmp/gesture")
    subprocess.run(["adb", "push", folder, "/data/local/tmp/gesture"], capture_output=True)
    shutil.rmtree(folder)
    try:
        done = subprocess.run(["adb", "shell", "sh", "/data/local/tmp/gesture/run.sh"],
                              capture_output=True, text=True, timeout=90)
    except subprocess.TimeoutExpired:
        print("ما انتهى رسم الإيماءة", flush=True)
        return ""
    if done.returncode or done.stderr:
        print("تعذّر رسم الإيماءة:", done.returncode, (done.stdout + done.stderr)[:300])
    return done.stdout.strip()


def explain():
    """Shows what the phone knows about the touch screen."""
    print(adb("shell", "dumpsys accessibility | grep -oE 'Bound services:.{0,80}|Enabled services:.{0,80}|touchExplorationEnabled=[a-z]*|requestMultiFingerGestures=[a-z]*|serviceHandlesDoubleTap=[a-z]*'"))
    print("شاشة اللمس:", DEVICE, MAX)
    watch = subprocess.Popen(["adb", "shell", "getevent", "-l", "-c", "4", DEVICE],
                             stdout=subprocess.PIPE, text=True)
    time.sleep(1)
    draw(tap(1))
    try:
        lines = watch.communicate(timeout=5)[0].splitlines()
    except subprocess.TimeoutExpired:
        watch.kill()
        lines = []
    print("وصل للنواة:", len(lines), *lines[:6], sep="\n  ")
    print(adb("shell", "getevent", "-lp", DEVICE)[:900])
    print(adb("shell", "dumpsys power | grep -E 'mWakefulness=|Display Power'"))
    print(adb("shell", "dumpsys window | grep -E 'mCurrentFocus|isKeyguardShowing'"))
    print(adb("logcat", "-d", "-s", "InputDispatcher", "InputReader", "InputManager", "talkback", "TalkAccessGesture")[-2500:])


# Hundreds of touches that end near the time when the reader decides what the finger wants.
if "stress" in sys.argv:
    random.seed(7)
    system = adb("shell", "pidof", "system_server").strip()
    for part in range(4):
        steps = []
        for _ in range(90):
            count = random.choice((1, 1, 1, 1, 2, 3))
            x, y = random.uniform(0.3, 0.6), random.uniform(0.35, 0.65)
            steps.append((frame(fingers(count, x, y), "down"), random.uniform(0.02, 0.3)))
            if random.random() < 0.4:
                x += random.uniform(-0.2, 0.2)
                y += random.uniform(-0.2, 0.2)
                steps.append((frame(fingers(count, x, y), "move"), random.uniform(0, 0.1)))
            steps.append((frame(fingers(count, x, y), "up"), random.uniform(0.02, 0.35)))
        draw(steps)
        subprocess.run(["adb", "shell", "input", "keyevent", "3"])
        if adb("shell", "pidof", "system_server").strip() != system:
            # Android itself broke down, and not the reader. The reason stands in the log.
            print("توقف نظام أندرويد نفسه:")
            print("\n".join(re.findall(r".*(?:Abort message|FATAL EXCEPTION IN SYSTEM|JNI ERROR|InputDispatcher.*(?:nconsisten|FATAL|Check failed)).*",
                                       adb("logcat", "-d")))[:1500])
            sys.exit(3)
    print("انتهى اللمس العشوائي")
    sys.exit(0)

# Android 11 and older have no gestures with several fingers.
if "one-finger" in sys.argv:
    TESTS = ONE_FINGER[:6] + ONE_FINGER[-6:-2]
elif "few" in sys.argv:
    # The complete list runs on one Android version only.
    TESTS = ONE_FINGER[:4] + TESTS[len(ONE_FINGER):]
WAYS = {
    "sides": {"R": "NEXT", "L": "PREVIOUS"},
    "mirrored": {"L": "NEXT", "R": "PREVIOUS"},
    "vertical": {"D": "NEXT", "U": "PREVIOUS"},
}
for way, expected in WAYS.items():
    if way in sys.argv:
        TESTS = [("%s %s" % (way, key), swipe(1, globals()[key]), action)
                 for key, action in expected.items()]
# ci/extension-test.sh has made a scheme for the settings app, a pack, and the menus of the edges.
if "schemes" in sys.argv:
    TESTS = [
        ("إيماءة خاصة بالتطبيق", swipe(1, U, D), "TA_STATUS"),
        ("إيماءة من الحزمة", swipe(1, D, U), "TA_WHERE"),
        ("إيماءة ما تغيرت", swipe(1, D), "SELECTED_SETTING_NEXT_ACTION"),
        ("من الوسط لليمين", swipe(1, R), "NEXT"),
        ("من الوسط لليسار", swipe(1, L), "PREVIOUS"),
    ]
    if "edges" in sys.argv:
        TESTS += [
            ("من الحافة اليسرى", from_edge(False), "TA_EDGE_LEFT"),
            ("من الحافة اليمنى", from_edge(True), "TA_EDGE_RIGHT"),
        ]
# The light engine of our own, in the folder engine.
if "engine" in sys.argv:
    TESTS = [
        ("لليمين", swipe(1, R), "NEXT"), ("لليسار", swipe(1, L), "PREVIOUS"),
        ("لتحت", swipe(1, D), "ROTOR_NEXT"), ("لفوق", swipe(1, U), "ROTOR_PREVIOUS"),
        ("لفوق ثم لتحت", swipe(1, U, D), "FIRST"), ("لتحت ثم لفوق", swipe(1, D, U), "LAST"),
        ("لليمين ثم لتحت", swipe(1, R, D), "ROTOR_SETTING"),
        ("لليمين ثم لفوق", swipe(1, R, U), "READ"),
        ("لليمين ثم لليسار", swipe(1, R, L), "BACK"), ("لتحت ثم لليمين", swipe(1, D, R), "MENU"),
        ("لليسار ثم لفوق", swipe(1, L, U), "NOTIFICATIONS"),
    ]
    if "several" not in sys.argv:
        # Android 10 and older join the corner of a gesture that is drawn this fast. A finger is
        # slower, so these are checked on the newer versions.
        TESTS = TESTS[:4] if "straight" in sys.argv else TESTS[:6] + TESTS[8:9]
    else:
        TESTS += [
            ("إصبعين نقرة", tap(2), "PAUSE"), ("3 أصابع لفوق", swipe(3, U), "PAGE_NEXT"),
            ("3 أصابع لتحت", swipe(3, D), "PAGE_PREVIOUS"),
            ("إصبعين 3 نقرات", tap(2, 3), "ITEMS"),
        ]
        if int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0) < 33:
            TESTS += [("4 أصابع لليسار", swipe(4, L), "ROTOR_SETTING")]
        else:
            TESTS += [
                ("3 أصابع 4 نقرات", tap(3, 4), "COPY_SPOKEN"),
                ("لف إصبعين لليمين", turn(50), "ROTOR_SETTING"),
                ("لف إصبعين لليسار", turn(-50), "ROTOR_SETTING_BACK"),
                ("إصبعين لتحت", swipe(2, D), "READ"),
                ("4 أصابع نقرة فوق", [(frame(fingers(4, 0.5, 0.3), "down"), 0.03),
                                       (frame(fingers(4, 0.5, 0.3), "up"), 0)], "FIRST"),
                ("فرك بإصبعين", rub(), "BACK"),
                ("من الحافة السفلية", from_bottom(0.25), "HOME"),
                ("من الحافة السفلية بعيد", from_bottom(0.6, 0.08), "RECENTS"),
            ]


def heard():
    log = adb("logcat", "-d", "-s", "TalkAccessSpeech")
    return [s.strip() for s in re.findall(r"TalkAccessSpeech: (.*)", log)]


# Walks through the list of the settings, and says what the reader said.
if "walk" in sys.argv:
    adb("shell", "am", "force-stop", "com.android.settings")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
    time.sleep(4)
    print("عند الفتح:", " | ".join(heard()))
    print("عند الفتح، النوافذ:", " | ".join(
        re.findall(r"TalkAccessWindow: (.*)", adb("logcat", "-d", "-s", "TalkAccessWindow"))))
    ways = []
    for way, times in ((R, 32), (L, 6)):
        adb("logcat", "-c")
        for _ in range(times):
            draw(swipe(1, way))
            time.sleep(0.9)
        ways.append(heard())
        for kind in ("text", "voice"):
            log = adb("logcat", "-d", "-s", "TalkAccessSpeed")
            speed = sorted(int(t) for t in re.findall(kind + r" (\d+)", log))
            if speed:
                print("السرعة: %s: %s: الوسط %d ملي ثانية، الأبطأ %d، العدد %d" % (
                    sys.argv[1], kind, speed[len(speed) // 2], speed[-1], len(speed)))
        log = adb("logcat", "-d", "-s", "TalkAccessSpeed")
        for part in ("answers", "starts"):
            speed = sorted(int(t) for t in re.findall("tts %s (\\d+)" % part, log))
            if speed:
                print("محرك النطق %s: %s" % (part, speed[len(speed) // 2]))
        done = re.findall(r"TalkAccessGesture: (\w+)", adb("logcat", "-d", "-s", "TalkAccessGesture"))
        print("السحبات: %d، عرفها القارئ: %d" % (times, len(done)))
        for line in re.findall(r"scroll: .*", adb("logcat", "-d", "-s", "TalkAccessSpeed")):
            print(line.strip())
        print("المسموع:", " | ".join(ways[-1]))
    # Some old phones do not see this corner every time.
    corners = "several" in sys.argv
    for _ in range(4 if corners else 1):
        adb("logcat", "-c")
        draw(swipe(1, R, U))
        time.sleep(12)
        if "READ" in adb("logcat", "-d", "-s", "TalkAccessGesture"):
            break
    read = heard()
    draw(tap(1))
    time.sleep(1)
    stopped = len(heard())
    time.sleep(4)
    print("القراءة:", " | ".join(read))
    there = ways[0]
    twice = sum(1 for a, b in zip(there, there[1:]) if a == b)
    end = there.index("Nothing more") if "Nothing more" in there else len(there)
    # In one direction no row may come twice.
    # A row has at least two words. Several buttons can have the same short name.
    returned = [s for i, s in enumerate(there[:end]) if s in there[:i] and "," in s]
    print("%s: %s: رجع لعنصر قاله قبل: %s" % (
        "error" if returned else "سليم", sys.argv[1], " | ".join(returned) or "لا"))
    good = not returned and len(set(there)) >= 14 and twice <= 3 and len(set(ways[1])) >= 4 and (len(read) >= 3 or not corners)
    good = good and len(heard()) <= stopped + 1
    print(("سليم" if good else "error") + ": المشي في القائمة، مختلف %d من %d، مكرر %d" % (
        len(set(there)), len(there), twice))
    sys.exit(0 if good else 1)
# The actions of an item, sliders and typing.
if {"work", "menu", "update", "own", "second", "words", "voice", "translate", "ext", "ocr", "locked", "web", "details", "call", "form", "more", "braille", "last", "whatsapp", "finger", "typing", "iphone", "notes", "apple", "users"} & set(sys.argv):
    label, bad = sys.argv[1], 0

    def hear(steps, wait=1.5):
        adb("logcat", "-c")
        # Android 5.0 does not empty its log when somebody asks for it.
        old = len(heard())
        draw(steps)
        time.sleep(wait)
        return " | ".join(heard()[old:])

    def press(*ends):
        """Presses the button and waits until the reader says how it ended. The internet is slow."""
        text = hear(tap(1, 2), 3)
        for _ in range(25):
            if any(end in text for end in ends):
                break
            time.sleep(3)
            text = " | ".join(heard())
        return text

    def expect(name, text, *words):
        global bad
        good = any(word in text for word in words)
        # After "am start" with these flags Android 5.0 thinks that our window is hidden, and then its
        # double tap does nothing. The reader itself goes on.
        known = not good and {"own", "update"} & set(sys.argv) and label.endswith(" 21")
        bad += not good and not known
        print("%s: %s: %s: %s" % (
            "سليم" if good else "معلومة" if known else "error", label, name, text[:150]))

    def go_to(word, most=40):
        way = []
        for _ in range(most):
            item = hear(swipe(1, R), 1)
            if word in item or word.upper() in item and word in ("Delete", "Agree and translate", "Download it", "Save"):
                if not way or way[-1]:
                    return item
                # The swipe before was slow, so this one may still move the reader on.
                time.sleep(1)
                moved = heard()[-1:]
                if not moved or word in moved[0]:
                    return item
                back = hear(swipe(1, L), 2)
                if word in back:
                    return back
                item = moved[0] + " <- " + back
            way.append(item)
        print("ما لقى", word, "في:", way)
        if "No text" in way:
            print(adb("logcat", "-d", "-s", "TalkAccessWindow")[-700:])
        return ""

    def open_menu():
        for _ in range(5):
            text = hear(swipe(1, D, R), 2.5)
            if "Talk Access menu" in text:
                return text
            # Only the first half was seen, and the rotor has spoken a letter.
            hear(swipe(1, L))
            hear(swipe(1, R))
        return ""

    def group(number):
        """Opens one group of our settings. 0 is the screen with all groups."""
        # Android 5.0 hides a window from the reader when its old task was cleared.
        flags = "0x18000000" if label.endswith(" 21") else "0x10008000"
        if label.endswith(" 21"):
            adb("shell", "input", "keyevent", "3")
            time.sleep(3)
        adb("shell", "am start -W -f %s -n com.talkaccess.reader/.MainActivity --ei section %d" % (flags, number))
        time.sleep(4)

    if "update" in sys.argv:
        def version():
            found = re.search(r"versionCode=(\d+)", adb("shell", "dumpsys", "package", "com.talkaccess.reader"))
            return int(found.group(1)) if found else 0

        old = version()
        # Another check has found a version already. A new process knows nothing about it.
        adb("shell", "kill $(pidof com.talkaccess.reader)")
        time.sleep(12)
        group(7)
        button = go_to("Check for updates", 30)
        expect("زر التحديث", button, "Check for updates")
        if not button:
            print(adb("logcat", "-d", "-s", "TalkAccessSpeech", "TalkAccessGesture", "TalkAccessWindow")[-1500:])
            print("\n".join(re.findall(r".*mCurrentFocus.*", adb("shell", "dumpsys", "window"))))
            print("\n".join(re.findall(r".*(?:TouchStates|TouchedWindows|down=).*", adb("shell", "dumpsys", "input")))[:800])
        # First the real place on the internet, which very old phones cannot reach.
        real = press("newest", "too old", "failed", "ready")
        print("معلومة: %s: التحديث من الإنترنت: %s" % (label, real))
        adb("shell", "settings", "put", "global", "talk_access_test_update", "1")
        if "too old" in real:
            # The button opens the page in the browser, and then begins again.
            print("صفحة التنزيل:", hear(tap(1, 2), 6))
            adb("shell", "am", "force-stop", "com.android.browser")
            group(7)
            for _ in range(30):
                item = hear(swipe(1, R), 1)
                if "Check for updates" in item or "The update failed" in item:
                    break
        expect("لقى النسخة", press("newest", "too old", "failed", "ready"), "Version 9.9 is ready")
        text = hear(tap(1, 2), 10)
        print("التنزيل:", text)
        expect("التنزيل", text, "Loading the update")
        # Android asks the user, and the reader presses the button.
        for _ in range(12):
            if version() != old:
                break
            item = hear(swipe(1, R), 1)
            if re.search(r"(^|\| )(update|install)[^|]*button", item, re.I):
                print("الزر:", item, "| بعده:", hear(tap(1, 2), 12))
                break
        for _ in range(10):
            if version() != old:
                break
            time.sleep(3)
        expect("النسخة بعد التحديث", str(version()), str(old + 1))
        time.sleep(20)
        print("بعد التحديث:", " | ".join(heard())[-300:])
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        if "Application Error" in adb("shell", "dumpsys", "window"):
            print("محرك النطق في الجوال الوهمي تعطل، ونسكر رسالته")
            adb("shell", "input", "keyevent", "66")
            time.sleep(3)
        said = ""
        for attempt in range(5):
            said = hear(swipe(1, R), 3)
            if said:
                break
        print("تكلم في السحبة:", attempt + 1)
        if not said:
            print(adb("logcat", "-d", "-s", "TalkAccessGesture", "TalkAccessWindow", "TalkAccess")[-800:])
            print("\n".join(re.findall(r".*(?:mCurrentFocus|mFocusedApp).*", adb("shell", "dumpsys", "window"))))
            print(adb("shell", "dumpsys accessibility | head -25")[:1500])
        expect("القارئ رجع بعد التحديث", said, *"abcdefghijklmnopqrstuvwxyz")
        adb("shell", "am", "force-stop", "com.android.settings")
        sys.exit(1 if bad else 0)
    if "ocr" in sys.argv:
        adb("shell", "settings", "put", "global", "talk_access_test_update", "1")
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        for _ in range(4):
            place = hear(swipe(1, R))

        def read(choice):
            open_menu()
            expect("قراءة الصور في القائمة", go_to("Read text from pictures", 20), "Read text")
            print("الاختيار:", hear(tap(1, 2), 3))
            go_to(choice)
            return hear(tap(1, 2), 5)

        def wait_for(*words):
            text = ""
            for _ in range(20):
                text = " | ".join(heard())
                if any(word in text for word in words):
                    break
                time.sleep(3)
            return text

        expect("يسأل قبل التنزيل", read("whole screen"), "megabytes")
        go_to("Download it")
        hear(tap(1, 2), 5)
        text = wait_for("The text that I found", "failed", "no text")
        expect("التنزيل وقراءة الشاشة", text, "The text that I found")
        lines = [hear(swipe(1, R), 1) for _ in range(8)]
        print("السطور:", lines)
        expect("نص الشاشة", " ".join(lines), "Network", "Connected", "Search", "Apps")
        adb("shell", "input", "keyevent", "4")
        time.sleep(2)
        read("this item")
        text = wait_for("failed", "no text", place.split(",")[0].split(" ")[0])
        print("العنصر:", place)
        expect("قراءة عنصر", text, place.split(",")[0].split(" ")[0])
        adb("shell", "settings", "delete", "global", "talk_access_test_update")
        sys.exit(1 if bad else 0)
    if {"web", "form", "finger", "typing", "iphone", "notes", "apple", "users"} & set(sys.argv):
        def rotor(name):
            for _ in range(30):
                said = hear(swipe(1, R, D))
                if name in said:
                    return said
            return ""

        def tool(name):
            adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/com.talkaccess.ext.compat.LuaActivity "
                "--es path /data/data/com.talkaccess.reader/files/extensions/tools/%s/main.lua" % name)
            time.sleep(8)

    if "finger" in sys.argv:
        # Only to find out what an app feels, with the times.
        def felt(name, steps):
            adb("logcat", "-c")
            draw(steps)
            time.sleep(3)
            log = adb("logcat", "-d", "-v", "time", "-s", "TalkAccessSpeech", "TalkAccessTouch", "TalkAccessGesture")
            for line in re.findall(r":(\d+\.\d+) \w/TalkAccess(\w+)\(.*?\): (.*)", log):
                print(name, *line)

        def down_up(x, y, length):
            place = [(x, y)]
            return [(frame(place, "down"), length), (frame(place, "up"), 0.09)]

        tool("finger")
        for name, x, y in (("على العنصر", 0.5, 0.3), ("برا العنصر", 0.5, 0.7)):
            go_to("feel me", 6)
            felt("تثبيت " + name, down_up(x, y, 0.05) + down_up(x, y, 1.5))
        for length in (0.04, 0.08, 0.25, 0.6):
            hear(swipe(1, L), 2)
            felt("نقرة %s" % length, down_up(0.5, 0.7, length))
        sys.exit(0)
    if "form" in sys.argv:
        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)
        if version >= 33:
            # A button that wants a real finger, like the one for voice messages, and a key that
            # types when the finger leaves it.
            tool("finger")
            go_to("feel me", 6)
            place = [(0.5, 0.3)]
            held = [(frame(place, "down"), 0.05), (frame(place, "up"), 0.09)]
            held += [(frame(place, "down"), 1.5), (frame(place, "up"), 0)]
            felt = hear(held, 3)
            expect("التطبيق يحس بالإصبع", felt, "finger down")
            touch = adb("logcat", "-d", "-s", "TalkAccessTouch", "TalkAccessGesture")
            print("الإصبع:", felt, re.findall(r"TalkAccess\w+: (.*)", touch))
            expect("والإصبع ارتفعت", felt, "finger up")
            key = [(0.5, 0.7)]
            typed = hear([(frame(key, "down"), 0.05), (frame(key, "up"), 0)], 2)
            touch = adb("logcat", "-d", "-s", "TalkAccessTouch", "TalkAccessGesture")
            print("المفتاح:", typed, re.findall(r"TalkAccess\w+: (.*)", touch))
            expect("النقر على مفتاح داخل التطبيق", typed, "typed")
            expect("واسم المفتاح", typed, "lift key")
            expect("السحب بعد اللمس", hear(swipe(1, L), 2) + hear(swipe(1, R), 2), "e")
        tool("form")
        passed = [hear(swipe(1, R), 1.2) for _ in range(5)]
        print("بدون اسم:", passed)
        expect("السحب يتجاوز اللي بدون اسم", "نعم" if not any("item" in i for i in passed) else str(passed), "نعم")
        found = hear([(frame([(0.5, 0.45)], "down"), 0.6), (frame([(0.5, 0.45)], "up"), 0)], 2)
        expect("واللمس يلقاه", found, "button")
        open_menu()
        go_to("Give the item a name", 18)
        print("مربع الاسم:", hear(tap(1, 2), 4))
        # The letters of this tool can change their places on a slow phone.
        adb("shell", "input", "text", "zzz")
        time.sleep(2)
        go_to("OK")
        expect("حفظ الاسم", hear(tap(1, 2), 3), "Its name is now zzz")
        tool("form")
        expect("الاسم الجديد", go_to("zzz", 8), "zzz, button")
        if "several" not in sys.argv:
            sys.exit(1 if bad else 0)
        # Sentences are not in the rotor before the user wants them, like on the iPhone.
        group(3)
        go_to("Customize the rotor")
        hear(tap(1, 2), 3)
        go_to("Sentences")
        expect("إضافة للدوّار", hear(tap(1, 2), 3), "Sentences, number")
        tool("form")
        go_to("Ali came", 8)
        rotor("Sentences")
        expect("الجملة", hear(swipe(1, D), 2) + " | " + hear(swipe(1, D), 2), "sat down")
        rotor("Lines")
        lines = [hear(swipe(1, D), 2) for _ in range(3)]
        expect("السطر", " | ".join(lines), "The last line")
        go_to("one two three", 8)
        rotor("Actions")
        for wanted in ("Start of the text", "Start or end selecting"):
            for _ in range(8):
                if wanted in hear(swipe(1, D), 1.5):
                    break
            print("إجراء:", wanted, hear(tap(1, 2), 2))
        rotor("Words")
        expect("التحديد", hear(swipe(1, D), 2), "one, selected")
        expect("تحديد أكثر", hear(swipe(1, D), 2), "two, selected")
        expect("تحديد أقل", hear(swipe(1, U), 2), "two, not selected")
        sys.exit(1 if bad else 0)
    if "web" in sys.argv:
        tool("web")
        expect("فتح صفحة", go_to("Cities", 8), "Cities")
        expect("الدوّار: العناوين", rotor("Headings"), "Headings")
        plain = hear

        def hear(steps, wait=1.5):
            """An old phone does not see every swipe while it draws a page."""
            for _ in range(3):
                text = plain(steps, wait)
                seen = adb("logcat", "-d", "-s", "TalkAccessGesture")
                if text or "NEXT" in seen or "PREVIOUS" in seen:
                    break
                print("ما وصلت السحبة")
            if not text:
                time.sleep(4)
                text = " | ".join(heard())
                print("بعد انتظار:", text)
            return text

        expect("العنوان التالي", hear(swipe(1, D), 2), "Numbers")
        expect("عنوان تحت الشاشة", hear(swipe(1, D), 2), "Far away")
        expect("العنوان السابق", hear(swipe(1, U), 2), "Numbers")
        expect("دخول الجدول", go_to("City"), "table with 3 rows and 3 columns")
        expect("الدوّار: الصفوف", rotor("Rows of the table"), "Rows")
        expect("الصف التالي", hear(swipe(1, D), 2), "Riyadh, row 2")
        expect("الدوّار: الأعمدة", rotor("Columns of the table"), "Columns")
        expect("العمود التالي", hear(swipe(1, D), 2), "7 million, column 2, People")
        expect("المشي في الجدول", hear(swipe(1, R), 2), "column 3, Area")
        expect("الدوّار: الروابط", rotor("Links"), "Links")
        expect("الرابط التالي", hear(swipe(1, D), 5), "Last link")
        sys.exit(1 if bad else 0)
    if "locked" in sys.argv:
        print("عند التشغيل:", " | ".join(heard())[:300])
        adb("shell", "input", "keyevent", "224")
        time.sleep(3)
        items = [hear(swipe(1, R), 1.2) for _ in range(8)]
        print("شاشة القفل:", items)
        expect("القارئ يشتغل قبل فتح القفل", "نعم" if len(set(filter(None, items))) >= 2 else "", "نعم")
        # Swipe the lock away and look for the keys of the PIN.
        adb("shell", "input", "keyevent", "82")
        time.sleep(3)
        items = [hear(swipe(1, R), 1.2) for _ in range(14)]
        print("لوحة الرقم:", items)
        opened = open_menu()
        expect("القائمة قبل فتح القفل", opened, "Talk Access menu")
        sys.exit(1 if bad else 0)
    if "whatsapp" in sys.argv:
        # The app of the user. Without an account only its first screen can be checked.
        adb("shell", "am start -W -n com.ibrahim.whatsappaccess/.MainActivity")
        time.sleep(15)
        items = [hear(swipe(1, R), 1.5) for _ in range(14)]
        print("واتساب اكسس:", items)
        expect("التنقل في واتساب اكسس", "نعم" if len(set(filter(None, items))) >= 5 else "", "نعم")
        expect("كل عنصر له اسم", "نعم" if not any(i.startswith("item") for i in items) else "", "نعم")
        if any("edit box" in i for i in items):
            go_to("edit box", 20)
            print("المربع:", hear(tap(1, 2), 4))
            adb("shell", "input", "text", "966")
            time.sleep(2)
            print("الكتابة فيه:", " | ".join(heard()))
        adb("shell", "am", "force-stop", "com.ibrahim.whatsappaccess")
        sys.exit(1 if bad else 0)
    if "ext" in sys.argv:
        # ci/test.sh has put the extensions there.
        def run(name, wait=4):
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)
            for _ in range(3):
                hear(swipe(1, R))
            open_menu()
            go_to("Extensions", 18)
            print("الإضافات:", hear(tap(1, 2), 3))
            found = go_to(name, 30)
            said = hear(tap(1, 2), wait) if found else ""
            if not found:
                # An open list would lie above everything that comes later.
                adb("shell", "input", "keyevent", "4")
            return said

        expect("إضافة تنطق وتقرأ الشاشة", run("talker"), "lua says 42")
        expect("إضافة فيها خطأ", run("broken"), "Error in broken")
        expect("أداة لها شاشة", run("window", 6), "lua screen")
        expect("أمر مكتوب", run("order", 6), "order done")
        expect("إدارة الإضافات", run("Add and manage"), "Extensions")
        sys.exit(1 if bad else 0)
    if "translate" in sys.argv:
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        for _ in range(4):
            print("العنصر:", hear(swipe(1, R)))
        open_menu()
        expect("الترجمة في القائمة", go_to("Translate the item"), "Translate the item")
        expect("يسأل قبل الإرسال", hear(tap(1, 2), 4), "MyMemory")
        go_to("Agree and translate")
        text = hear(tap(1, 2), 10)
        for _ in range(8):
            if "Translating" in text and len(text.split("Translating")[-1]) > 5:
                break
            time.sleep(3)
            text = " | ".join(heard())
        print("معلومة: %s: الترجمة: %s" % (label, text))
        expect("الترجمة", text, "Translating")
        sys.exit(1 if bad else 0)
    if "voice" in sys.argv:
        # A phone without a microphone gets the sentence from a setting.
        def order(sentence, wait=5):
            adb("shell", "settings put global talk_access_test_say '%s'" % sentence)
            for _ in range(4):
                if "ASSISTANT" in gestures(swipe(1, D, L), wait):
                    break
            return " | ".join(heard())

        def gestures(steps, wait):
            adb("logcat", "-c")
            draw(steps)
            time.sleep(wait)
            return adb("logcat", "-d", "-s", "TalkAccessGesture")

        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        expect("سؤال عن الوقت", order("what time is it"), "battery")
        expect("الضغط بالكلام", order("press display"), "Display")
        expect("فتح تطبيق بالكلام", order("open settings"), "Settings")
        expect("ما يفهم", order("abc xyz"), "I did not understand: abc xyz")
        expect("مو موجود", order("press abc xyz"), "abc xyz is not on the screen")
        adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
        time.sleep(5)
        said = order("type hello")
        print("الكتابة بالكلام:", said)
        expect("الكتابة بالكلام", said, "hello", "no open edit box")
        adb("shell", "settings", "delete", "global", "talk_access_test_say")
        sys.exit(1 if bad else 0)
    several = "several" in sys.argv
