    if "board" in sys.argv:
        # The keys of VoiceOver while the user writes on a connected keyboard.
        device, board = None, None
        for line in adb("shell", "getevent", "-pl").splitlines():
            found = re.search(r"add device \d+: (\S+)", line)
            device = found[1] if found else device
            if re.search(r"name:.*AT Translated", line):
                board = device
        if not board:
            print("معلومة: %s: ما فيه لوحة مفاتيح للفحص" % label)
            sys.exit(0)
        CTRL, ALT, SHIFT, WIN, UP, LEFT, RIGHT, DOWN = 29, 56, 42, 125, 103, 105, 106, 108

        def keys(*codes):
            adb("logcat", "-c")
            data = b"".join(event(EV_KEY, code, 1) + event(EV_SYN, 0, 0) for code in codes)
            data += b"".join(event(EV_KEY, code, 0) + event(EV_SYN, 0, 0) for code in reversed(codes))
            with tempfile.NamedTemporaryFile(delete=False) as file:
                file.write(data)
            subprocess.run(["adb", "push", file.name, "/data/local/tmp/keys"], capture_output=True)
            adb("shell", "cat /data/local/tmp/keys > " + board)
            time.sleep(1.8)
            return " | ".join(heard())

        adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.lab/com.talkaccess.ext.compat.LuaActivity "
            "--es path /data/data/com.talkaccess.lab/files/tools/writing/main.lua")
        time.sleep(8)
        for _ in range(4):
            if "one two" in hear(swipe(1, R), 2):
                break
        print("المربع:", hear(tap(1, 2), 3))
        for name, pressed, wanted in (
                ("بداية النص", (WIN, UP), "Start of the text"),
                ("كلمة بعد", (ALT, RIGHT), "one"),
                ("كلمة ثانية", (ALT, RIGHT), "two"),
                ("تحديد كلمة", (ALT, SHIFT, RIGHT), "three, selected"),
                ("إلغاء تحديدها", (ALT, SHIFT, LEFT), "three, not selected"),
                ("بداية السطر", (WIN, LEFT), "Start of the text"),
                ("نهاية السطر", (WIN, RIGHT), "three"),
                ("الفقرة بعد", (ALT, DOWN), "six"),
                ("بداية السطر الثاني", (WIN, LEFT), "four"),
                ("كلمة قبل", (ALT, LEFT), "three"),
                ("نهاية النص", (WIN, DOWN), "End of the text"),
                ("تحديد لبداية الفقرة", (ALT, SHIFT, UP), "end, selected"),
                ("نسخ", (WIN, 46), "opied"),
                ("تحديد الكل", (WIN, 30), "whole text is selected"),
                ("قص", (WIN, 45), "ut"),
                ("تراجع", (WIN, 44), "Taken back"),
                ("لصق", (WIN, 47), "asted")):
            said = keys(*pressed)
            print("مفاتيح:", name, "|", said)
            expect("لوحة: " + name, said, wanted)
        front = " ".join(re.findall(r"mCurrentFocus.*", adb("shell", "dumpsys", "window")))
        expect("لوحة: ما انفتح شي ثاني", front, "lab")
        out = [keys(CTRL, ALT, RIGHT) for _ in range(3)]
        print("خروج من المربع:", out)
        expect("لوحة: الخروج من المربع", " ".join(out), "under the box")
        # Ctrl alone stops a long text, and then it goes on.
        adb("shell", "am start -W -f 0x10008000 -a android.settings.SETTINGS")
        time.sleep(4)

        def done():
            return re.findall(r"key (\w+)", adb("logcat", "-d", "-s", "TalkAccessGesture"))

        keys(CTRL, ALT, 48)
        stopped = (keys(CTRL), done())
        time.sleep(2)
        quiet = len(heard())
        time.sleep(3)
        still = len(heard()) == quiet
        on = (keys(CTRL), done())
        print("كنترول:", stopped, still, on)
        expect("لوحة: كنترول يوقف", "نعم" if still and "PAUSE" in stopped[1] else "لا", "نعم")
        expect("لوحة: كنترول يكمل", "نعم" if on[0] else "لا", "نعم")
        keys(1)
        expect("لوحة: رجوع", " ".join(done()), "BACK")
        sys.exit(1 if bad else 0)
    if "users" in sys.argv:
        # What the users wrote on the first of January.
        def turn_to(name, most=50):
            for _ in range(most):
                if name in hear(swipe(1, R, D), 1.3).split(" | "):
                    return True
            print("ما لقى في الدوّار:", name)
            return False

        def yes(good, text):
            return "نعم" if good else str(text)

        adb("shell", "setprop", "log.tag.TalkAccessFeed", "VERBOSE")
        tool("feed")
        go_to("Photo", 8)
        turn_to("Default navigation")
        seen = [hear(swipe(1, D), 2.5) for _ in range(5)]
        print("دليل انستقرام:", seen)
        good = len(seen) > 3 and "caption of sara" in seen[0] and "Photo by omar" in seen[1] and "caption of omar" in seen[2]
        expect("التنقل في انستقرام", yes(good, seen), "نعم")
        turn_to("Actions")
        offers = [hear(swipe(1, D), 1.3) for _ in range(14)]
        print("دليل أزرار المنشور:", offers)
        for name in ("Add to saved", "More actions for this post", "View tagged people"):
            expect("زر المنشور " + name, " | ".join(offers), name)
        adb("shell", "setprop", "log.tag.TalkAccessFeed", "INFO")

        tool("tweets")
        go_to("tweet of one", 8)
        turn_to("Default navigation")
        seen = [hear(swipe(1, D), 2.5) for _ in range(2)]
        side = [hear(swipe(1, R), 2) for _ in range(2)]
        print("دليل اكس:", seen, side)
        expect("التنقل في اكس", yes("tweet of two" in seen[0] and "tweet of three" in seen[1], seen), "نعم")

        # The letters begin where the last word was.
        tool("story")
        go_to("small picture", 10)
        turn_to("Words")
        words = [hear(swipe(1, D), 1.5), hear(swipe(1, D), 1.5)]
        turn_to("Characters")
        letters = [hear(swipe(1, D), 1.5) for _ in range(7)]
        print("دليل الأحرف بعد الكلمة:", words, letters)
        expect("الأحرف من مكان الكلمة", yes([i[:1] for i in letters[:3]] == ["p", "i", "c"], letters), "نعم")
        go_to("edit box", 10)
        turn_to("Characters")
        up = [hear(swipe(1, U), 1.5) for _ in range(4)]
        down = [hear(swipe(1, D), 1.5) for _ in range(2)]
        print("دليل الأحرف في المربع:", up, down)
        expect("الأحرف في المربع", yes(all(up) and all(down), up + down), "نعم")

        # At the last item: stop there, or go on with the first one.
        adb("shell", "setprop", "log.tag.TalkAccessWrap", "INFO")

        def ends():
            """Turns the choice and says what comes after the last tweet."""
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "3")
            time.sleep(4)
            go_to("Movement through the items", 30)
            chosen = hear(tap(1, 2), 2)
            tool("tweets")
            go_to("tweet of four", 20)
            return chosen, [hear(swipe(1, R), 5) for _ in range(4)]

        endless, round_ = ends()
        stop, last = ends()
        print("دليل التمرير:", endless, round_, "|", stop, last)
        expect("التمرير بدون نهاية", yes("endless" in endless and "Nothing more" not in str(round_) and any("tweets" in i or "tweet of one" in i for i in round_), round_), "نعم")
        expect("التمرير يتوقف", yes("stops" in stop and "Nothing more" in str(last) and not any("tweet of one" in i for i in last), last), "نعم")
        adb("shell", "setprop", "log.tag.TalkAccessWrap", "VERBOSE")

        # The extensions are gone. An old gesture that ran one is the usual one again.
        open_menu()
        first = [hear(swipe(1, R), 1.5) for _ in range(22)]
        adb("shell", "input", "keyevent", "4")
        print("دليل القائمة:", first)
        expect("القائمة بدون إضافات", yes(any("Describe" in i for i in first) and not any("xtension" in i for i in first), first), "نعم")

        # A tap, and then a second one that is held: also with a slow hand.
        tool("names")
        go_to("tip name", 6)

        def tap_and_hold(first, between, hold):
            steps = [(frame(fingers(1), "down"), first), (frame(fingers(1), "up"), between)]
            return hear(steps + [(frame(fingers(1), "down"), hold), (frame(fingers(1), "up"), 0)], 3)

        holds = [tap_and_hold(*times) for times in ((0.04, 0.1, 0.65), (0.2, 0.12, 0.65), (0.04, 0.3, 0.65), (0.04, 0.1, 2.2))]
        print("دليل الضغطة الثانية المطولة:", holds)
        kept = adb("shell", "cat /data/user_de/0/com.talkaccess.reader/shared_prefs/settings.xml /data/data/com.talkaccess.reader/shared_prefs/settings.xml /data/user_de/0/com.talkaccess.reader/shared_prefs/gestures.xml 2> /dev/null")
        print("دليل الإعدادات الباقية:", " ".join(re.findall(r'name="[^>]*', kept))[:1500])
        for _ in range(4):
            adb("logcat", "-c")
            longer = tap_and_hold(0.04, 0.1, 2.2)
            print("دليل التثبيت الطويل:", longer, re.findall(r"(\d+\.\d+) \w/(TalkAccess(?:Gesture|Touch|Speech))\(.*?\): (.*)", adb("logcat", "-d", "-v", "time")))
        # Since Android 14 a listener is asked one more thing, and the one of our test counts that too.
        each = 2 if int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0) >= 34 else 1
        expect("الضغطة الثانية المطولة", yes(all(len(set(re.findall(r"held \d+", i))) == each and "pressed" not in i for i in holds), holds), "نعم")

        # One switch for all hints.
        def detail(name):
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.ReadingActivity")
            time.sleep(4)
            go_to(name, 12)
            return hear(tap(1, 2), 3)

        detail("What you can do")
        loud = hear(swipe(1, R), 2)
        off = detail("Turn off all usage hints")
        calm = hear(swipe(1, R), 2)
        print("دليل التلميحات:", loud, "|", off, "|", calm)
        expect("تعطيل كل التلميحات", yes("double tap" in loud and ": on" in off and calm and "double tap" not in calm, [loud, off, calm]), "نعم")
        detail("Turn off all usage hints")
        detail("What you can do")

        # An item that is watched speaks when it changes.
        def from_menu(name):
            open_menu()
            there = go_to(name, 45)
            return there and hear(tap(1, 2), 4)

        tool("ticking")
        go_to("price", 6)
        started = from_menu("Say when this item changes")
        away = hear(swipe(1, R), 1.5)
        adb("logcat", "-c")
        time.sleep(14)
        told = heard()
        ended = from_menu("Say when this item changes")
        adb("logcat", "-c")
        time.sleep(10)
        silent = heard()
        print("دليل المراقبة:", started, "|", away, "|", told, "|", ended, "|", silent)
        expect("مراقبة عنصر", yes("price" in str(started) and len([t for t in told if t.startswith("price")]) >= 2, told), "نعم")
        expect("إيقاف المراقبة", yes("not watched" in str(ended) and "price" not in str(silent), [ended, silent]), "نعم")

        # A mark in a long list, and back to it from above and from below.
        tool("long")
        go_to("line 30 of", 34)
        offered = from_menu("Marks in long pages")
        kept = go_to("Mark this place", 4) and hear(tap(1, 2), 3)
        hear(swipe(1, D, U), 4)

        def to_mark():
            from_menu("Marks in long pages")
            row = go_to("line 30 of the story, long", 5)
            hear(tap(1, 2), 3)
            go = go_to("Go there", 3)
            went = hear(tap(1, 2), 25)
            return [row, go, went[-200:], hear(swipe(1, R), 2)]

        below = to_mark()
        hear(swipe(1, U, D), 6)
        above = to_mark()
        print("دليل العلامات:", offered, "|", kept, "|", below, "|", above)
        expect("حفظ علامة", str(kept), "marked")
        # After the menu was only closed, the reader is still where it was.
        open_menu()
        adb("shell", "input", "keyevent", "4")
        time.sleep(3)
        after = hear(swipe(1, R), 2)
        expect("المكان بعد إغلاق القائمة", after, "line 32 of")
        expect("الرجوع للعلامة", yes("line 31 of" in below[-1] and "line 31 of" in above[-1], [below, above]), "نعم")

        # The camera without the internet.
        adb("shell", "pm", "grant", "com.talkaccess.reader", "android.permission.CAMERA")
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.CameraActivity")
        time.sleep(6)
        go_to("Colors, without", 20)
        color = hear(tap(1, 2), 7)
        go_to("Light, without", 20)
        bright = hear(tap(1, 2), 7)
        print("دليل الكاشف:", color, "|", bright)
        expect("كاشف الألوان", color, "black", "gray", "white", "red", "orange", "yellow", "green", "turquoise", "blue", "purple", "pink", "brown", "beige", "Too dark")
        expect("كاشف الضوء", bright, "| dark", "dim light", "normal light", "bright", "dark |")
        adb("shell", "input", "keyevent", "3")

        # A sound pack of Jieshuo.
        adb("push", "ext/jieshuo.spk", "/sdcard/Download/jieshuo.zip")
        adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file:///sdcard/Download/jieshuo.zip")
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "2")
        time.sleep(4)
        go_to("Hear the sounds", 8)
        hear(tap(1, 2), 4)
        go_to("Add a pack", 6)
        hear(tap(1, 2), 6)
        found = go_to("jieshuo.zip", 25)
        taken = hear(tap(1, 2), 6)
        files = adb("shell", "ls", "/data/user_de/0/com.talkaccess.reader/files/sounds/jieshuo").split()
        print("دليل حزمة جيشو:", found, taken, files)
        expect("حزمة جيشو", yes({"click.wav", "button.wav", "row.wav", "text.wav", "edge.wav", "key.wav"} <= set(files), files), "نعم")

        # The new settings, and the vibration.
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "2")
        time.sleep(4)
        go_to("Vibrat", 8)
        shakes = hear(tap(1, 2), 2)
        hear(swipe(1, L), 2)
        log = adb("logcat", "-d", "-s", "TalkAccessVibration")
        system = [line.strip()[:200] for line in adb("shell", "dumpsys", "vibrator_manager").splitlines() if "talkaccess" in line or "mCapabilities" in line][-3:]
        print("دليل الاهتزاز:", shakes, "|", log[-200:], "|", system)
        expect("الاهتزاز مع التنقل", yes("TalkAccessVibration:" in log, log), "نعم")
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.ReadingActivity")
        time.sleep(4)
        expect("إعداد الإجراءات", go_to("Say that an item has actions", 12), "on")
        off = hear(tap(1, 2), 2)
        adb("shell", "input", "keyevent", "3")
        time.sleep(3)
        quiet = [hear(swipe(1, R), 1.5) for _ in range(8)]
        print("دليل ذكر الإجراءات:", off, quiet)
        expect("بدون ذكر الإجراءات", yes("has actions" not in str(quiet), quiet), "نعم")

        # A flick on the lock screen opens the lock and not the list of the apps.
        adb("shell", "input", "keyevent", "223")
        time.sleep(3)
        adb("shell", "input", "keyevent", "224")
        time.sleep(4)
        hear(from_bottom(0.6, 0.08), 4)
        where = adb("shell", "dumpsys", "window", "policy")
        locked = re.findall(r"(?:showing|mIsShowing|isKeyguardShowing)=(\w+)", where)[:2]
        front = re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))[:1]
        print("دليل القفل والرئيسية:", locked, front)
        expect("الرئيسية من القفل", yes("ecents" not in str(front), front), "نعم")
        sys.exit(1 if bad else 0)
    if "apple" in sys.argv:
        # The guide of Apple for VoiceOver, and the granular browsing of Jieshuo.
        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)

        def turn_to(name, most=50):
            for _ in range(most):
                if name in hear(swipe(1, R, D), 1.3).split(" | "):
                    return True
            print("ما لقى في الدوّار:", name)
            return False

        def section(number):
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", str(number))
            time.sleep(4)

        def choose(word, most=22):
            """Goes to an action with swipes down and does it."""
            seen = []
            for _ in range(most):
                item = hear(swipe(1, D), 1.3)
                if word in item.split(" | "):
                    return hear(tap(1, 2), 2.5)
                seen.append(item)
            print("ما لقى الإجراء:", word, seen)
            return ""

        def yes(good, text):
            return "نعم" if good else str(text)

        def line(*points):
            """One finger draws these points."""
            whole = []
            for (a, b), (c, d) in zip(points, points[1:]):
                whole += [(a + (c - a) * i / 6, b + (d - b) * i / 6) for i in range(6)]
            whole.append(points[-1])
            steps = [(frame([whole[0]], "down"), 0.01)]
            steps += [(frame([p], "move"), 0.005) for p in whole[1:]]
            return steps + [(frame([whole[-1]], "up"), 0.05)]

        def sounds():
            return re.findall(r"TalkAccessSound: (\S+)", adb("logcat", "-d", "-s", "TalkAccessSound"))

        adb("shell", "pm", "grant", "com.talkaccess.reader", "android.permission.CAMERA")
        if version >= 33:
            adb("shell", "pm", "grant", "com.talkaccess.reader", "android.permission.POST_NOTIFICATIONS")

        # The parts of a message.
        tool("story")
        go_to("Hello my friend", 6)
        begun = hear(swipe(1, L, D), 4)
        by = go_to("Divide by", 4)
        lines = [hear(swipe(1, R), 1.5) for _ in range(5)]

        def divide(name):
            go_to("Divide by", 60)
            hear(tap(1, 2), 3)
            go_to(name, 14)
            return hear(tap(1, 2), 4)

        larger = divide("Words")
        go_to("Divide by", 60)
        words = [hear(swipe(1, R), 1.5) for _ in range(4)]
        asked = divide("Custom")
        go_to("edit box", 4)
        adb("shell", "input", "text", ",")
        time.sleep(2)
        go_to("Done", 12)
        custom = hear(tap(1, 2), 4)
        go_to("Divide by", 10)
        commas = [hear(swipe(1, R), 1.5) for _ in range(4)]
        adb("shell", "input", "keyevent", "4")
        time.sleep(3)
        again = hear(swipe(1, L, D), 4) + " | " + go_to("Divide by", 4)
        print("دليل التصفح الدقيق:", begun, "|", by, "|", lines, "|", larger, "|", words, "|", asked, "|", custom, "|", commas, "|", again)
        expect("بدء التصفح الدقيق", begun + by, "Divide by: Lines")
        expect("أسطر الرسالة", yes(len(set(lines)) >= 3 and all(0 < len(i) < 90 for i in lines[:3]), lines), "نعم")
        expect("الكلمات", yes("Divide by: Words" in larger and all(i and " " not in i.strip() for i in words), [larger] + words), "نعم")
        expect("التقسيم بالفاصلة", yes(any("near the river," in i and "market" not in i for i in commas), commas), "نعم")
        expect("يحفظ التقسيم", again, "Divide by: Custom, comma")
        print("رجوع للأسطر:", divide("Lines"))
        adb("shell", "input", "keyevent", "4")
        time.sleep(3)

        # The text itself is changed in there.
        tool("story")
        go_to("edit box", 8)
        begun = hear(swipe(1, L, D), 3)
        second = [hear(swipe(1, L), 1.5) for _ in range(3)] + [hear(swipe(1, R), 1.5)]
        hear(tap(1, 2), 4)
        go_to("Change this part", 4)
        asked = hear(tap(1, 2), 4)
        adb("shell", "input", "text", "XY")
        time.sleep(2)
        go_to("OK", 12)
        changed = hear(tap(1, 2), 5)
        print("دليل تحرير السطر:", begun, "|", second, "|", asked, "|", changed)
        expect("تعديل السطر", changed, "Changed. second line thereXY")
        hear(tap(1, 2), 4)
        go_to("Delete this part", 6)
        gone = hear(tap(1, 2), 5)
        print("دليل حذف السطر:", gone)
        expect("حذف السطر", gone, "third one", "first line")
        hear(swipe(1, L, D), 2.5)
        turn_to("Edit")
        undone = choose("Undo")
        whole = hear(swipe(1, L), 2) + " | " + hear(swipe(1, R), 2)
        print("دليل التراجع:", undone, "|", whole)
        expect("التراجع", undone, "Taken back")
        expect("رجع السطر", whole, "second line thereXY")

        # All that can be done with a text.
        turn_to("Edit")
        offers = [hear(swipe(1, D), 1.3) for _ in range(12)]
        print("دليل إجراءات الكتابة:", offers)
        for name in ("Copy all of it", "Cut all of it", "Paste", "Select the word", "Select all", "Undo", "Dictate"):
            expect("إجراء " + name, " | ".join(offers), name)
        hear(swipe(1, L), 2)
        hear(swipe(1, R), 2)
        turn_to("Edit")
        word = choose("Select the word")
        place = hear(tap(3), 2.5)
        turn_to("Edit")
        deleted = choose("Delete what is selected, or all")
        turn_to("Edit")
        again = choose("Undo")
        print("دليل الكلمة:", word, "|", place, "|", deleted, "|", again)
        expect("تحديد الكلمة", word, "selected")
        expect("ثلاث أصابع تقول المحدد", place, "Selected:")
        expect("حذف المحدد", deleted, "What was selected is deleted")
        # Visual lines, and the sizes for selecting.
        turn_to("Lines")
        rows = [hear(swipe(1, U), 1.5) for _ in range(2)] + [hear(swipe(1, D), 1.5) for _ in range(2)]
        turn_to("Text selection")
        units = [hear(swipe(1, D), 1.3) for _ in range(5)]
        print("دليل الأسطر:", rows, "|", units)
        expect("أسطر المربع", " | ".join(rows), "line")
        expect("وحدات التحديد", " | ".join(units), "Sentences")
        # A double tap where the user writes moves the cursor to the ends.
        hear(tap(1, 2), 5)
        ends = [hear(tap(1, 2), 3), hear(tap(1, 2), 3)]
        print("دليل طرفي النص:", ends)
        expect("طرفا النص بنقرتين", yes({"Start of the text", "End of the text"} <= set(" | ".join(ends).split(" | ")), ends), "نعم")
        adb("shell", "input", "keyevent", "4")
        time.sleep(2)

        # A picture has its own actions.
        tool("story")
        go_to("small picture", 10)
        turn_to("Actions")
        offers = [hear(swipe(1, D), 1.3) for _ in range(4)]
        print("دليل الصورة:", offers)
        expect("إجراءات الصورة", " | ".join(offers), "Describe the picture")
        expect("سؤال عن الصورة", " | ".join(offers), "Ask about the picture")

        # Misspelled words: a swipe to the side chooses a better one.
        adb("shell", "setprop", "log.tag.TalkAccessSpelling", "VERBOSE")
        tool("spell")
        go_to("edit box", 5)
        turn_to("Misspelled words")
        wrong = hear(swipe(1, D), 7)
        if "spell checker" not in wrong:
            better = [hear(swipe(1, R), 1.5), hear(swipe(1, R), 1.5)]
            fixed = hear(tap(1, 2), 3)
            print("دليل التصحيح:", wrong, better, fixed)
            expect("اختيار التصحيح", yes(better[0] and better[0] != better[1] and "Replaced: " + better[1] in fixed, better + [fixed]), "نعم")

        # Handwriting.
        tool("spell")
        go_to("edit box", 5)
        open_menu()
        go_to("Handwriting", 40)
        on = hear(tap(1, 2), 4)
        drawn = [hear(line((0.5, 0.3), (0.5, 0.6)), 3)]
        drawn += [hear(line((0.3, 0.35), (0.7, 0.35), (0.3, 0.6), (0.7, 0.6)), 3)]
        other = hear(swipe(2, D), 2)
        space = hear(swipe(2, R), 2)
        less = hear(swipe(2, L), 2)
        kind = [hear(swipe(3, D), 2), hear(tap(3), 2)]
        off = hear(rub(), 3)
        print("دليل الكتابة اليدوية:", on, drawn, other, space, less, kind, off)
        expect("بدء الكتابة اليدوية", on, "Handwriting. Small letters")
        expect("الحرف المرسوم", yes(drawn[0] in ("l", "i") and drawn[1] == "z", drawn), "نعم")
        expect("بديل الحرف", yes(len(other) == 1 and other != drawn[1], other), "نعم")
        expect("مسح", less, "deleted")
        expect("نوع الأحرف", " ".join(kind), "Capital letters Capital letters")
        expect("إنهاء الكتابة اليدوية", off, "Handwriting is off")
        now = hear(swipe(1, L), 2) + hear(swipe(1, R), 2)
        print("دليل النص بعد الرسم:", now)
        adb("shell", "input", "keyevent", "3")
        time.sleep(4)
        open_menu()
        go_to("Handwriting", 40)
        hear(tap(1, 2), 4)
        app = hear(line((0.7, 0.35), (0.5, 0.3), (0.3, 0.38), (0.5, 0.45), (0.7, 0.52), (0.5, 0.6), (0.3, 0.55)), 4)
        print("دليل فتح تطبيق بالرسم:", app)
        expect("البحث عن تطبيق بالرسم", app, "apps:", "No app")
        hear(rub(), 3)

        # The camera.
        seen = hear(tap(4, 3), 8)
        there = go_to("Describe what is in front of me", 8)
        pressed = hear(tap(1, 2), 4)
        closed = hear(tap(4, 3), 4)
        print("دليل الكاميرا:", seen, "|", there, "|", pressed, "|", closed)
        expect("شاشة الكاميرا", there, "Describe what is in front of me")
        expect("بدون مفتاح", pressed, "Gemini")

        # The keys of VoiceOver on a keyboard.
        if version >= 31:
            tool("story")
            boards = adb("shell", "getevent", "-lp").split("add device")
            boards = [re.search(r"/dev/input/event\d+", b).group(0) for b in boards if "KEY_LEFTALT" in b and "KEY_SPACE" in b]
            names = {"ctrl": 29, "alt": 56, "right": 106, "left": 105, "q": 16, "b": 48, "a": 30, "esc": 1, "m": 50, "up": 103, "down": 108}

            def key(*wanted):
                adb("logcat", "-c")
                for board in boards[:1]:
                    data = [event(EV_KEY, names[n], 1) + event(EV_SYN, 0, 0) for n in wanted]
                    data += [event(EV_KEY, names[n], 0) + event(EV_SYN, 0, 0) for n in reversed(wanted)]
                    with tempfile.NamedTemporaryFile() as file:
                        file.write(b"".join(data))
                        file.flush()
                        subprocess.run(["adb", "push", file.name, "/data/local/tmp/keys"], capture_output=True)
                    adb("shell", "cat /data/local/tmp/keys > " + board)
                time.sleep(2)
                return " | ".join(heard())

            keys = [key("ctrl", "alt", "right"), key("ctrl", "alt", "right"), key("ctrl", "alt", "left"), key("ctrl", "alt", "q"), key("right"), key("ctrl", "alt", "q")]
            print("دليل المفاتيح:", boards, keys)
            expect("مفاتيح فويس أوفر", yes(all(keys[:3]), keys), "نعم")
            expect("التنقل السريع", yes("Quick keys: on" in keys[3] and keys[4] and "Quick keys: off" in keys[5], keys), "نعم")
            key("ctrl", "alt", "left")
            pairs = [key("left", "right"), key("up", "left"), key("up", "right"), key("up", "left"), key("left", "right")]
            print("دليل السهمين معا:", pairs)
            expect("السهمين معا", yes("Quick keys: on" in pairs[0] and all(pairs[1:4]) and "Quick keys: off" in pairs[4], pairs), "نعم")
            bar = [key("ctrl", "alt", "m"), key("alt", "up")]
            print("دليل شريط الحالة:", bar, adb("logcat", "-d", "-s", "TalkAccessGesture:I")[-200:])
            expect("إشعارات من شريط الحالة", adb("logcat", "-d", "-s", "TalkAccessGesture:I"), "NOTIFICATIONS")
            adb("shell", "input", "keyevent", "4")
            time.sleep(2)

        # Feeling a picture with the finger. The answer of Gemini is a fixed one here.
        adb("shell", "setprop", "log.tag.TalkAccessPicture", "VERBOSE")
        tool("story")
        open_menu()
        go_to("Describe pictures", 30)
        hear(tap(1, 2), 3)
        go_to("Explore the whole screen", 12)
        opened = hear(tap(1, 2), 7)
        felt = [hear(swipe(1, R), 2) for _ in range(3)]
        print("دليل استكشاف الصورة:", opened, felt)
        expect("استكشاف الصورة", yes("red car" in opened + str(felt) and "a man" in opened + str(felt), (opened, felt)), "نعم")
        adb("shell", "input", "keyevent", "4")
        time.sleep(2)

        # The notes about version 184. On a message with its own actions the rotor stays as it was.
        tool("story")
        go_to("Hello my friend", 6)
        silent = [hear(tap(3, 2), 2.5), hear(swipe(1, R), 2), hear(tap(3, 2), 2.5), hear(swipe(1, L), 2)]
        print("دليل ثلاث أصابع نقرتين:", silent)
        expect("إيقاف النطق", yes("Speech off" in silent[0] and "Speech on" in silent[2] and silent[3], silent), "نعم")
        # A real hand taps slowly. Four taps must not become two times two.
        slow = []
        for _ in range(4):
            slow += [(frame(fingers(3), "down"), 0.09), (frame(fingers(3), "up"), 0.3)]
        copied = [hear(slow, 3), hear(tap(3, 4), 3)]
        print("دليل أربع نقرات:", copied)
        expect("أربع نقرات بثلاث أصابع", yes(all("Copied" in c for c in copied), copied), "نعم")
        # An icon of the home screen can share its app.
        adb("shell", "input", "keyevent", "3")
        time.sleep(4)
        found = go_to("Settings", 25) or go_to("Chrome", 25)
        if found:
            turn_to("Actions")
            offers = [hear(swipe(1, D), 1.5) for _ in range(5)]
            print("دليل مشاركة تطبيق:", found, offers)
            expect("مشاركة التطبيق من أيقونته", " | ".join(offers), "Share the link of the app")
        # Both volume keys bring a resting reader back.
        for board in boards[:1] if version >= 31 else []:
            names.update({"louder": 115, "quieter": 114})
            for _ in range(3):
                # A slow phone needs seconds for one press, and then they do not belong together.
                adb("shell", "for i in 1 2 3; do input keyevent 26; sleep 0.3; done")
                time.sleep(8)
                print("دليل الضغطات:", re.findall(r"(\d+:\d+\.\d+) .*?(side button.*)", adb("logcat", "-d", "-v", "time", "-s", "TalkAccess"))[-6:])
                adb("shell", "input", "keyevent", "224")
                adb("shell", "wm", "dismiss-keyguard")
                time.sleep(3)
                quiet = hear(swipe(1, R), 2)
                if not quiet:
                    break
            back = key("louder", "quieter")
            time.sleep(3)
            print("دليل زري الصوت:", quiet, "|", back)
            expect("زرا الصوت يرجعانه", yes(not quiet and "Talk Access is on" in back, (quiet, back)), "نعم")

        # How much of the processor the reader takes while nobody does anything.
        def busy(seconds):
            def ticks():
                pid = adb("shell", "pidof", "com.talkaccess.reader").split()[:1]
                parts = adb("shell", "cat", "/proc/%s/stat" % pid[0]).rsplit(")", 1)[-1].split() if pid else []
                return int(parts[11]) + int(parts[12]) if len(parts) > 12 else 0
            before = ticks()
            time.sleep(seconds)
            return round((ticks() - before) * 1.0 / seconds, 1)

        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(15)
        idle = busy(30)
        adb("shell", "input", "keyevent", "223")
        time.sleep(8)
        dark = busy(30)
        adb("shell", "input", "keyevent", "224")
        adb("shell", "wm", "dismiss-keyguard")
        time.sleep(5)
        sensors = [i for i in adb("shell", "dumpsys", "sensorservice").split("\n") if "talkaccess" in i.lower() and "active" in i.lower()][:3]
        wakes = [i.strip() for i in adb("shell", "dumpsys", "power").split("\n") if "talkaccess" in i.lower() and "WAKE_LOCK" in i][:3]
        print("دليل البطارية: المعالج بالمئة والشاشة تعمل", idle, "والشاشة مطفأة", dark, "حساسات", sensors, "منع النوم", wakes)
        expect("الاستهلاك والجوال ساكن", yes(idle <= 3 and dark <= 1, (idle, dark)), "نعم")
        expect("لا يمنع نوم الجوال", yes(not wakes, wakes), "نعم")

        # The sounds of the lock, and the news about a new version.
        adb("shell", "settings", "put", "global", "talk_access_test_update", "1")
        adb("logcat", "-c")
        adb("shell", "input", "keyevent", "223")
        time.sleep(4)
        locked = sounds()
        adb("logcat", "-c")
        adb("shell", "input", "keyevent", "224")
        time.sleep(3)
        adb("shell", "wm", "dismiss-keyguard")
        time.sleep(12)
        opened = sounds()
        said = " | ".join(heard())
        notice = re.findall(r"android\.(?:title|text)=String \(([^)]*)\)", adb("shell", "dumpsys", "notification", "--noredact"))
        adb("shell", "settings", "put", "global", "talk_access_test_update", "0")
        print("دليل القفل:", locked, opened, said, [n for n in notice if "ersion" in n])
        expect("صوت القفل", " ".join(locked), "lock")
        expect("صوت فتح القفل", yes("unlock" in opened, opened), "نعم")
        expect("خبر التحديث", said, "There is a new Talk Access")
        expect("إشعار التحديث", " | ".join(notice), "There is a new version")
        sys.exit(1 if bad else 0)
    if "braille" in sys.argv:
        PLACES = [(0.85, 0.3), (0.85, 0.5), (0.85, 0.7), (0.15, 0.3), (0.15, 0.5), (0.15, 0.7)]

        def dots(names, hold=0.05):
            points = [PLACES[int(n) - 1] for n in names]
            return [(frame(points, "down"), hold), (frame(points, "up"), 0.05)]

        def keyboard():
            return adb("shell", "settings", "get", "secure", "default_input_method").strip()

        usual = keyboard()
        adb("shell", "ime", "enable", "com.talkaccess.reader/.BrailleKeyboard")
        adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
        time.sleep(5)
        open_menu()
        go_to("Braille keyboard")
        opened = hear(tap(1, 2), 6)
        print("اللوحة:", keyboard(), "|", opened)
        if "six fingers" not in opened:
            go_to("edit box", 6)
            opened += hear(tap(1, 2), 4)
        if "Keyboard hidden" in opened:
            # Seen once on Android 14: the search box lost the keyboard while it opened.
            opened = hear(tap(1, 2), 4)
            print("فتح ثاني:", opened)
        expect("فتح لوحة برايل", opened, "Hold the screen with six fingers")
        expect("تعرف مكان الأصابع", hear(dots("123456", 1.8), 2), "Ready. The screen looks away")
        written = [hear(dots(d), 1.5) for d in ("125", "24")]
        print("الحروف:", written)
        expect("حرف ببرايل", " ".join(written), "h")
        # With dots 1 to 3 on the left of a screen that looks away, left and right are turned.
        hear(swipe(1, L), 1.5)
        expect("سماع النص", hear(swipe(2, D), 2), "hi")
        hear(swipe(2, R), 1.5)
        left = hear(swipe(2, D), 2)
        expect("حذف الكلمة", "نعم" if left and "hi" not in left else left, "نعم")
        for d in ("125", "24"):
            hear(dots(d), 1)
        print("دليل اقتراح برايل:", hear(swipe(1, D), 6))
        expect("وضع الأوامر", hear(swipe(3, L), 2), "Commands")
        obeyed = [hear(dots("123"), 3), hear(dots("4"), 2), hear(dots("134"), 2), hear(dots("134"), 2), hear(dots("56"), 2)]
        print("دليل أوامر برايل:", obeyed)
        expect("أوامر برايل", "نعم" if obeyed[1] and "Speech off" in obeyed[2] and "Speech on" in obeyed[3] and obeyed[4] else str(obeyed), "نعم")
        expect("وضع الكتابة", hear(swipe(3, L), 2), "Writing")
        expect("تغيير اللغة", hear(swipe(2, U), 2), "Arabic braille")
        written = [hear(dots(d), 1.5) for d in ("134", "12")]
        expect("حرف عربي", " ".join(written), "\u0645")
        hear(swipe(2, U), 2)
        hear(swipe(3, D), 4)
        expect("رجوع للوحة العادية", keyboard(), usual)
        expect("الإيماءات بعد اللوحة", hear(swipe(1, R), 2) + hear(swipe(1, R), 2), "e", "a")
        adb("shell", "ime", "set", usual)
        sys.exit(1 if bad else 0)
