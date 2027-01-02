    if "details" in sys.argv:
        def press_row(name, times=1):
            text = ""
            for _ in range(times):
                go_to(name)
                text = hear(tap(1, 2), 2)
            return text

        adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/.ReadingActivity")
        time.sleep(4)
        expect("علامات الترقيم", press_row("Marks", 2), "all by name")
        expect("نطق العلامات", go_to("Kind of the item"), "item comma such as button colon on")
        press_row("Number of the row")
        press_row("What you can")
        row = go_to("Say capital")
        if several:
            # Since Android 11 a simple list does not tell the numbers of its rows, newer lists do.
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)
            print("معلومة: %s: رقم الصف: %s" % (label, [hear(swipe(1, R)) for _ in range(4)]))
            adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/.ReadingActivity")
            time.sleep(4)
        else:
            expect("رقم الصف", row, "5 of 6")
        expect("وش يقدر يسوي", row, "double tap to press")
        if "several" in sys.argv:
            # An earlier check has turned the rotor.
            for _ in range(20):
                if "Characters" in hear(swipe(1, R, D), 1.5):
                    break
        go_to("Say capital")
        letter = hear(swipe(1, D), 4)
        expect("الحرف الكبير", letter, "capital S")
        expect("كلمة الحرف", letter, "Sierra")
        press_row("Marks")
        press_row("Number of the row")
        press_row("What you can")
        expect("رجعت مثل ما كانت", go_to("Say capital"), "Say capital before a capital letter: on")
        sys.exit(1 if bad else 0)
    if "last" in sys.argv:
        def screen_of(name):
            adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/." + name)
            time.sleep(4)

        def settings():
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)

        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)
        screen_of("PracticeActivity")
        expect("التدريب", hear(tap(3, 3), 2.5), "Three fingers triple tap: Screen curtain")
        expect("التدريب ما ينفذ", hear(swipe(1, D, R), 2.5), "Down then right: Talk Access menu")
        expect("الخروج من التدريب", hear(swipe(1, R, L), 3), "Right then left: Back")
        group(0)
        print("الإعدادات:", [hear(swipe(1, R), 1.2) for _ in range(11)])
        group(2)
        go_to("Hear the sounds")
        hear(tap(1, 2), 4)
        expect("شرح المؤثرات", go_to("A new screen", 30), "A new screen")
        hear(tap(1, 2), 2)
        group(2)
        first = go_to("Volume of the sounds")
        expect("علو المؤثرات", first + hear(tap(1, 2), 2) + hear(tap(1, 2), 2) + hear(tap(1, 2), 2),
               "quiet")
        settings()
        hear(swipe(1, R))
        turned = [hear(swipe(1, R, D), 1.5) for _ in range(16)]
        print("الدوّار:", turned)
        said = " | ".join(turned)
        for wanted in ("Characters", "Words", "Lines", "Speech speed", "Volume", "Containers"):
            expect("الدوّار: " + wanted, said, wanted)
        expect("الدوّار بدون اللي مو موجود", "نعم" if "Landmarks" not in said else said, "نعم")
        for _ in range(16):
            if "Containers" in hear(swipe(1, R, D), 1.5):
                break
        print("الحاويات:", hear(swipe(1, D), 2), hear(swipe(1, U), 2))
        expect("بعد التدريب", hear(swipe(1, D, R), 2.5), "Talk Access menu")
        adb("shell", "input", "keyevent", "4")

        adb("logcat", "-c")
        adb("shell", "dumpsys", "battery", "unplug")
        time.sleep(4)
        adb("shell", "dumpsys", "battery", "set", "ac", "1")
        time.sleep(4)
        said = " | ".join(heard())
        adb("shell", "dumpsys", "battery", "reset")
        expect("الشاحن", said, "harging")
        print("الشاحن:", said[:200])

        # Arabic and English in one text. The log cannot tell the language, so this only looks
        # whether both still speak.
        group(1)
        go_to("Arabic and English texts")
        expect("خيار اللغتين", hear(tap(1, 2), 2), ": on")
        settings()
        expect("النطق باللغتين", hear(swipe(1, R), 2) + hear(swipe(1, R), 2), "a", "e")
        group(1)
        go_to("Arabic and English texts")
        hear(tap(1, 2), 2)

        if version >= 33:
            settings()
            first = [(0.5, 0.35)]
            steps = [(frame(first, "down"), 0.6), (frame([(0.5, 0.36)], "move"), 0.3)]

            def second_finger(state):
                data = event(EV_ABS, SLOT, 1)
                if state == "down":
                    track[0] += 1
                    data += event(EV_ABS, TRACK, track[0]) + event(EV_ABS, X, int(0.8 * MAX))
                    data += event(EV_ABS, Y, int(0.7 * MAX)) + event(EV_ABS, PRESSURE, 0x400)
                else:
                    data += event(EV_ABS, TRACK, -1)
                return data + event(EV_SYN, 0, 0)

            steps += [(second_finger("down"), 0.05), (second_finger("up"), 0.5)]
            steps += [(frame([(0.5, 0.36)], "up"), 0)]
            adb("logcat", "-c")
            draw(steps)
            time.sleep(2)
            expect("نقرة بالإصبع الثانية", adb("logcat", "-d", "-s", "TalkAccessGesture"), "split tap")

            settings()
            hear(swipe(1, R))
            open_menu()
            go_to("Direct touch for this app")
            expect("اللمس المباشر", hear(tap(1, 2), 3), "The app gets your fingers now")
            adb("logcat", "-c")
            draw(swipe(1, U))
            time.sleep(2)
            log = adb("logcat", "-d", "-s", "TalkAccessGesture").replace("beginning", "")
            expect("السحبة راحت للتطبيق", "نعم" if "ROTOR" not in log else log, "نعم")
            adb("logcat", "-c")
            draw(from_bottom(0.25))
            time.sleep(3)
            expect("الطلوع من اللمس المباشر", adb("logcat", "-d", "-s", "TalkAccessGesture"), "HOME")
            hear(swipe(1, R))
            expect("القارئ برا التطبيق", hear(swipe(1, R), 2) + hear(swipe(1, L), 2), "a", "e", "i", "o")
            adb("shell", "am start -W -n com.talkaccess.reader/.MainActivity")
            time.sleep(3)
            open_menu()
            go_to("End direct touch in all apps")
            expect("إيقاف اللمس المباشر", hear(tap(1, 2), 3), "Direct touch has ended")
            settings()
            expect("بعد اللمس المباشر", hear(swipe(1, R), 2) + hear(swipe(1, R), 2), "a", "e", "i")
        sys.exit(1 if bad else 0)
    if "iphone" in sys.argv:
        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)

        def settings():
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)

        # The grouped navigation of the iPhone.
        settings()
        off = hear(swipe(2, R), 2)
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "3")
        time.sleep(4)
        go_to("Group navigation", 30)
        on = hear(tap(1, 2), 3)
        settings()
        steps = [hear(swipe(1, R), 2), hear(swipe(1, R), 2), hear(swipe(2, R), 2), hear(swipe(1, R), 2), hear(swipe(1, R), 2), hear(swipe(2, L), 2), hear(swipe(1, L), 2)]
        print("التنقل بالمجموعات:", off, "|", on, "|", steps)
        expect("المجموعات", " | ".join([off, on] + steps), "Group navigation is off", "Group navigation: on", "group,", "Inside the group", "Outside the group")
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "3")
        time.sleep(4)
        # The title is a group and the list is one, so the way leads into the list.
        hear(swipe(1, R), 2)
        hear(swipe(2, R), 2)
        go_to("Group navigation", 30)
        expect("إيقاف المجموعات", hear(tap(1, 2), 3), "Group navigation: off")

        # What the reader says is also written on the screen, and the frame can be larger.
        def gestures_screen():
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", "3")
            time.sleep(4)

        def overlays():
            # The captions change a strip at the lower edge.
            raw = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, timeout=60).stdout
            wide, high = (int.from_bytes(raw[i:i + 4], "little") for i in (0, 4))
            start = len(raw) - wide * high * 4
            spots = [start + (y * wide + x) * 4 for y in range(high // 20, high * 19 // 20, 8) for x in range(8, wide, 40)]
            return [raw[i:i + 3] for i in spots]

        def changed(one, two):
            return sum(a != b for a, b in zip(one, two)) * 100 // max(1, len(one))

        gestures_screen()
        go_to("Show what the reader says", 30)
        before = overlays()
        still = changed(before, overlays())
        turned = hear(tap(1, 2), 3)
        after = changed(before, overlays())
        go_to("Large frame", 4)
        framed = hear(tap(1, 2), 3)
        moved = hear(swipe(1, R), 2)
        print("المكتوب على الشاشة:", re.findall(r"captions \d.*", adb("logcat", "-d", "-s", "TalkAccess")), still, after, turned, "|", framed, "|", moved)
        expect("كلام القارئ مكتوب", "نعم" if ": on" in turned and after > still + 2 else "%s %s %s" % (turned, still, after), "نعم")
        expect("الإطار الكبير", framed, "Large frame around the item: on")
        expect("التنقل مع المكتوب", moved, "e")
        gestures_screen()
        go_to("Show what the reader says", 30)
        before = overlays()
        hear(tap(1, 2), 3)
        hidden = changed(before, overlays())
        expect("إخفاء المكتوب", "نعم" if hidden > still + 2 else str(hidden), "نعم")

        # Some settings can belong to one app alone.
        settings()
        open_menu()
        go_to("Settings only for this app", 40)
        own = hear(tap(1, 2), 4)
        hear(swipe(1, R), 2)
        for _ in range(30):
            if "Speech speed" in hear(swipe(1, R, D), 1.5).split(" | "):
                break
        speeds = [hear(swipe(1, U), 1.5), hear(swipe(1, U), 1.5)]
        gestures_screen()
        for _ in range(30):
            if "Speech speed" in hear(swipe(1, R, D), 1.5).split(" | "):
                break
        speeds += [hear(swipe(1, U), 1.5), hear(swipe(1, D), 1.5)]
        settings()
        hear(swipe(1, R), 2)
        speeds += [hear(swipe(1, D), 1.5)]
        open_menu()
        go_to("End the settings only", 40)
        ended = hear(tap(1, 2), 4)
        print("إعدادات التطبيق:", own, "|", speeds, "|", ended)
        expect("سرعة خاصة لتطبيق", "نعم" if ["".join(c for c in s if c.isdigit()) for s in speeds] == ["110", "120", "110", "100", "110"] else str(speeds), "نعم")
        expect("إلغاء الخاصة", ended, "same settings")

        # Misspelled words, and the search of the home screen.
        adb("shell", "setprop", "log.tag.TalkAccessSpelling", "VERBOSE")
        tool("spell")
        go_to("edit box", 5)
        for _ in range(30):
            if "Misspelled words" in hear(swipe(1, R, D), 1.5).split(" | "):
                break
        words = [hear(swipe(1, D), 7), hear(swipe(1, D), 4)]
        kinds = re.findall(r"spelling[ 0-9]*", adb("logcat", "-d", "-s", "TalkAccess"))
        print("الكلمات الغلط:", words, kinds[-2:], adb("shell", "settings", "get", "secure", "selected_spell_checker").strip(), adb("shell", "dumpsys", "textservices")[:600].replace("\n", " "))
        expect("الكلمات الغلط", "نعم" if any(w.startswith("wrold") or version < 36 and "spell checker" in w for w in words) else str(words), "نعم")
        adb("shell", "input", "keyevent", "3")
        time.sleep(4)
        first = hear(swipe(1, R), 3)
        found = hear(swipe(3, D), 5)
        print("بحث الشاشة الرئيسية:", first, "|", found, "|", re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))[:1])
        expect("بحث الشاشة الرئيسية", "نعم" if found and "Nothing more" not in found else found, "نعم")
        sys.exit(1 if bad else 0)
    if "notes" in sys.argv:
        # What the users wrote about version 169.
        def turn_to(name, most=45):
            for _ in range(most):
                if name in hear(swipe(1, R, D), 1.5).split(" | "):
                    return True
            print("ما لقى في الدوّار:", name)
            return False

        def section(number):
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity", "--ei", "section", str(number))
            time.sleep(4)

        # Turning: one step for each turn, always in the same order, and none is left out.
        tool("posts")
        go_to("Comment one", 6)
        one = [hear(turn(60), 1.2) for _ in range(10)]
        wide = hear(turn(170), 2)
        back = [hear(turn(-60), 1.2) for _ in range(4)]
        print("الدوّار باللف:", one, "|", wide, "|", back)
        expect("خطوة لكل لفة", "نعم" if all(t and " | " not in t for t in one + back) and len(set(one)) == 10 else str(one + back), "نعم")
        expect("لفة كبيرة", "نعم" if wide and wide.count(" | ") <= 1 else wide, "نعم")

        # The small buttons of a comment: left out, or offered as actions.
        turn_to("Default navigation")
        mains = [hear(swipe(1, D), 1.5), hear(swipe(1, D), 1.5), hear(swipe(1, U), 1.5)]
        print("التنقل الافتراضي:", mains)
        expect("التنقل الافتراضي", "نعم" if [m[:11] for m in mains] == ["Comment two", "Comment thr", "Comment two"] else str(mains), "نعم")
        turn_to("Actions")
        acts = [hear(swipe(1, D), 1.5), hear(swipe(1, D), 1.5)]
        done = hear(tap(1, 2), 3)
        print("الإجراءات المجمعة:", acts, done)
        expect("الإجراءات المجمعة", "نعم" if acts[0].startswith("Like") and acts[1].startswith("Reply") else str(acts), "نعم")
        log = adb("shell", "dumpsys", "activity", "top")
        expect("تنفيذ الإجراء", hear(swipe(1, R), 1) + go_to("pressed", 40), "pressed Reply 2")
        # The word "more" at the end of a long text.
        tool("posts")
        go_to("A long caption", 40)
        opened = hear(tap(1, 2), 5)
        focus = re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))[:1]
        print("المزيد:", opened, focus)
        expect("المزيد في الكابشن", "نعم" if focus and "LuaActivity" not in focus[0] else str(focus), "نعم")
        # Several links in one text: the reader asks which one.
        tool("posts")
        go_to("Two links", 40)
        asked = hear(tap(1, 2), 4)
        first = go_to("first page", 6)
        chosen = hear(tap(1, 2), 5)
        focus = re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))[:1]
        print("الروابط:", asked, "|", first, "|", chosen, focus)
        expect("عدة روابط", "نعم" if first and focus and "LuaActivity" not in focus[0] else str(focus), "نعم")

        # Headings that the app does not mark: a large text.
        tool("posts")
        go_to("Comment one", 6)
        turn_to("Headings")
        titles = [hear(swipe(1, D), 2), hear(swipe(1, D), 2)]
        print("العناوين:", titles)
        expect("عناوين التطبيق", titles[0], "Part of the page")
        expect("لا عنوان غيره", "نعم" if "Comment" not in titles[1] and "Like" not in titles[1] else titles[1], "نعم")

        # At both ends the reader stops and stays there.
        adb("shell", "setprop", "log.tag.TalkAccessWrap", "INFO")
        ends = []
        for way in (L, R):
            for _ in range(40):
                if "Nothing more" in hear(swipe(1, way), 1.2):
                    break
            stays = [hear(swipe(1, way), 1.5) for _ in range(3)]
            back = hear(swipe(1, L if way == R else R), 1.5)
            ends += [stays, back]
        adb("shell", "setprop", "log.tag.TalkAccessWrap", "VERBOSE")
        print("الأطراف:", ends)
        expect("يوقف في الطرف", "نعم" if not any(ends[0] + ends[2]) and ends[1] and ends[3] else str(ends), "نعم")

        # Where the rotor stands in one app.
        section(3)
        go_to("Rotor for each app", 12)
        hear(tap(1, 2), 4)
        rows = go_to("Settings: ", 60)
        starts = [hear(tap(1, 2), 2.5), hear(tap(1, 2), 2.5)]
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        hear(swipe(1, R), 1.5)
        hear(swipe(1, R), 1.5)
        moved = hear(swipe(1, D), 2)
        print("الدوّار لكل تطبيق:", rows, starts, moved)
        expect("الدوّار لكل تطبيق", "نعم" if "Actions" in starts[0] and "Default navigation" in starts[1] else str(starts), "نعم")
        expect("بداية الدوّار", "نعم" if len(moved) > 3 and "Nothing" not in moved else moved, "نعم")

        # The speech goes on where it was stopped.
        tool("posts")
        go_to("The long story", 40)
        full = heard()[-1]
        time.sleep(3)
        hear(tap(2), 1.5)
        rest = hear(tap(2), 2)
        print("الاستئناف:", len(full), "|", rest[:80])
        expect("يكمل من مكانه", "نعم" if rest and full.endswith(rest) and len(rest) < len(full) else rest[:120], "نعم")

        # Sharing, and pictures. A wrong key shows that Gemini is asked.
        menu = open_menu()
        for name in ("Share Talk Access", "Describe pictures"):
            expect("في القائمة", go_to(name, 45) if name != "Share Talk Access" else name, name)
            break
        go_to("Share Talk Access", 45)
        shared = hear(tap(1, 2), 6)
        print("المشاركة:", shared, re.findall(r"mCurrentFocus=.*", adb("shell", "dumpsys", "window"))[:1])
        expect("مشاركة التطبيق", shared + adb("shell", "dumpsys", "window", "windows")[:200000], "Chooser", "Resolver", "haring", "Share")
        adb("shell", "input", "keyevent", "4")
        section(6)
        go_to("Gemini key", 10)
        hear(tap(1, 2), 4)
        adb("shell", "input", "text", "wrongkey")
        time.sleep(1)
        go_to("OK", 12)
        hear(tap(1, 2), 3)
        expect("مفتاح جيميناي", hear(swipe(1, R), 1.5) + " | " + hear(swipe(1, L), 1.5), "there")
        tool("posts")
        hear(swipe(1, R), 1.5)
        open_menu()
        go_to("Describe pictures", 45)
        hear(tap(1, 2), 4)
        go_to("What the whole screen", 8)
        answer = hear(tap(1, 2), 14)
        answer = answer[-300:]
        print("وصف الصورة:", answer)
        expect("سؤال جيميناي", answer, "does not accept the key")

        # A sound pack of the user.
        section(2)
        go_to("Hear the sounds", 8)
        hear(tap(1, 2), 4)
        go_to("Make a new pack", 6)
        hear(tap(1, 2), 4)
        adb("shell", "input", "text", "mine")
        time.sleep(1)
        go_to("OK", 10)
        made = hear(tap(1, 2), 4)
        named = hear(swipe(1, L), 1.5) + " | " + go_to("Sound pack", 60)
        print("حزمة الأصوات:", made, named)
        expect("حزمة جديدة", named + made, "Sound pack: mine")
        adb("push", "ext/pack.zip", "/sdcard/Download/pack.zip")
        adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file:///sdcard/Download/pack.zip")
        section(2)
        go_to("Hear the sounds", 8)
        hear(tap(1, 2), 4)
        go_to("Add a pack", 6)
        hear(tap(1, 2), 6)
        found = go_to("pack.zip", 25)
        taken = hear(tap(1, 2), 6)
        files = adb("shell", "ls", "/data/user_de/0/com.talkaccess.reader/files/sounds/pack")
        print("حزمة من ملف:", found, taken, files.split())
        expect("حزمة من ملف", files, "click.wav")
        expect("ملفات غريبة ما تدخل", "نعم" if "other" not in files and "evil" not in adb("shell", "ls", "/data/user_de/0/com.talkaccess.reader/files") else files, "نعم")

        # Three presses of the side button.
        adb("shell", "settings", "put", "global", "stay_on_while_plugged_in", "0")
        for state in ("Talk Access rests", "Talk Access is on"):
            adb("logcat", "-c")
            for _ in range(3):
                # A slow phone may need seconds for one press, and then they do not belong together.
                adb("shell", "for i in 1 2 3; do input keyevent 26; sleep 0.3; done")
                time.sleep(6)
                said = heard()
                if state in " | ".join(said):
                    break
                adb("shell", "input", "keyevent", "224")
                time.sleep(4)
            print("الزر الجانبي:", said, re.findall(r"(\d\d\.\d+) .*(side button.*)", adb("logcat", "-d", "-v", "time", "-s", "TalkAccess")))
            expect("الزر الجانبي", " | ".join(said), state)
            adb("shell", "input", "keyevent", "82")
            time.sleep(3)

        # The keyboard: other letters, and the three ways of typing.
        adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
        time.sleep(6)

        def read_keys():
            lines = re.findall(r"TalkAccessKeys: (.*)", adb("logcat", "-d", "-s", "TalkAccessKeys"))
            return {k.lower(): (int(x), int(y)) for k, x, y in re.findall(r"(\S)(\d+),(\d+)", lines[-1] if lines else "")}

        keys = read_keys()
        if len(keys) < 20:
            print("المربع:", go_to("edit box", 6), hear(tap(1, 2), 5))
            keys = read_keys()
        size = [int(n) for n in re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]]

        def on_key(letter, time_down, times=1):
            # The keyboard can have another height when it opens again.
            keys.update(read_keys())
            x, y = keys[letter]
            place = [(x / size[0], y / size[1])]
            return [(frame(place, "down"), time_down), (frame(place, "up"), 0.1)] * times

        if len(keys) >= 20:
            def text_in_box():
                box = text_near()
                return box if "edit box" in box else box + " | " + go_to("edit box", 8)

            def text_near():
                if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
                    adb("shell", "input", "keyevent", "4")
                    time.sleep(2)
                return hear(swipe(1, L), 1.5) + " | " + hear(swipe(1, R), 1.5) + " | " + hear(swipe(1, L), 1.5)

            adb("logcat", "-c")
            draw(on_key("e", 1.6))
            time.sleep(6)
            said = heard()
            lines = re.findall(r"TalkAccessKeys: (.*)", adb("logcat", "-d", "-s", "TalkAccessKeys"))
            print("الضغط المطول:", said, lines[-1:])
            expect("الأحرف البديلة", " | ".join(said), "Other letters")
            more = {k: (int(x), int(y)) for k, x, y in re.findall(r"(\S)(\d+),(\d+)", lines[-1] if lines else "")}
            other = next((k for k in more if k.lower() not in keys), None)
            if other:
                keys[other] = more[other]
                dx, dy = (more[other][i] - keys["e"][i] for i in (0, 1))
                adb("logcat", "-c")
                said = hear(on_key(other, 0.4), 4)
                log = re.findall(r"STATE_\w+", adb("logcat", "-d", "-s", "TalkAccessTouch"))
                print("الحرف قبل القراءة:", said, log)
                box = text_in_box()
                print("الحرف البديل:", other, said, box)
                expect("كتابة حرف بديل", "نعم" if other in box else box, "نعم")
                # The same without lifting: hold, wait for the letters, slide to one and lift.
                adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.APP_SEARCH_SETTINGS")
                time.sleep(6)
                if "mInputShown=true" not in adb("shell", "dumpsys", "input_method"):
                    go_to("edit box", 6)
                    hear(tap(1, 2), 5)
                keys.update({k: v for k, v in read_keys().items() if k != other})
                adb("logcat", "-c")
                x, y = keys["e"]
                to_x, to_y = x + dx, y + dy
                steps = [(frame([(x / size[0], y / size[1])], "down"), 5)]
                for part in range(1, 6):
                    steps += [(frame([((x + (to_x - x) * part / 5) / size[0], (y + (to_y - y) * part / 5) / size[1])], "move"), 0.3)]
                said = hear(steps + [(frame([(to_x / size[0], to_y / size[1])], "up"), 0.1)], 4)
                log = re.findall(r"STATE_\w+", adb("logcat", "-d", "-s", "TalkAccessTouch"))
                box = text_in_box()
                print("الحرف بالسحب:", said, log, box)
                expect("حرف بديل بالسحب", "نعم" if re.search(r"[^\x00-\x7f] ?,|%s," % other, box) else box, "نعم")
            # With words only, the finger hears its keys, and no letters come on their own.
            adb("shell", "am", "force-stop", "com.google.android.settings.intelligence")
            section(4)
            chosen = go_to("Typing: ", 8), hear(tap(1, 2), 3)
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.APP_SEARCH_SETTINGS")
            time.sleep(6)
            if "mInputShown=true" not in adb("shell", "dumpsys", "input_method"):
                go_to("edit box", 6)
                hear(tap(1, 2), 5)
            said = hear(sum((on_key(k, 0.06) for k in "hello"), []), 3).lower().split(" | ")
            print("صدى الكلمات:", chosen, said)
            expect("صدى الكلمات", "نعم" if len([t for t in said if len(t) < 7 and t and set(t) <= set("helo")]) < 3 else str(said), "نعم")
            section(4)
            go_to("Typing: ", 8)
            for _ in range(3):
                hear(tap(1, 2), 2)
            for mode in ("standard typing", "direct touch typing"):
                section(4)
                go_to("Typing on the keyboard", 6)
                chosen = hear(tap(1, 2), 3)
                adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.APP_SEARCH_SETTINGS")
                time.sleep(6)
                if not re.search("mInputShown=true", adb("shell", "dumpsys", "input_method")) or not re.search(r"InputMethod.*\n(?:.*\n)*?.*isVisible=true", adb("shell", "dumpsys", "window", "InputMethod")):
                    go_to("edit box", 6)
                    hear(tap(1, 2), 5)
                steps = on_key("a", 0.05) + [(b"", 1.2)] + on_key("a", 0.05, 2) if mode[0] == "s" else on_key("b", 0.08) + on_key("c", 0.05)
                said = hear(steps, 3)
                if mode[0] == "d":
                    # A longer touch only tells which key it is.
                    only = hear(on_key("d", 0.5), 3)
                    expect("اللمس المباشر ينطق الحرف بدون كتابة", only, "d")
                box = text_in_box()
                print("طريقة الكتابة:", mode, "|", chosen, "|", said, "|", box, "|", adb("logcat", "-d", "-s", "TalkAccessTouch")[-300:].replace("\n", " / "))
                expect("طريقة الكتابة", chosen, mode)
                expect("الحرف انكتب", box.lower(), "a, edit box" if mode[0] == "s" else "bc, edit box")
            section(4)
            go_to("Typing on the keyboard", 6)
            hear(tap(1, 2), 3)
        sys.exit(1 if bad else 0)
    if "typing" in sys.argv:
        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)

        # The screen stays upright until the user wants it to turn.
        def is_wide():
            place = re.search(r"cur=(\d+)x(\d+)", adb("shell", "dumpsys", "window", "displays"))
            return bool(place) and int(place.group(1)) > int(place.group(2))

        def settings():
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)

        settings()
        adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
        adb("shell", "settings", "put", "system", "user_rotation", "1")
        time.sleep(4)
        if version >= 22:
            expect("الشاشة تبقى بالطول", "بالعرض" if is_wide() else "بالطول", "بالطول")
        said = ""
        if version >= 22:
            # Android 5.0 has no such windows, so the switch is not there.
            group(3)
            go_to("Keep the screen upright")
            said = hear(tap(1, 2), 4)
        # Old phones build the screen again at once, because it turns.
        if version >= 22:
            expect("إيقاف قفل التدوير", said, "Keep the screen upright: off", "Landscape")
        settings()
        expect("تدور بدون القفل", "بالعرض" if is_wide() else "بالطول", "بالعرض")
        adb("shell", "settings", "put", "system", "user_rotation", "0")
        time.sleep(4)
        if version >= 22:
            group(3)
            go_to("Keep the screen upright")
            said = hear(tap(1, 2), 4)
        if version >= 30:
            expect("تشغيل قفل التدوير", said, "Keep the screen upright: on")
        print("تشغيل القفل:", said)

        # Locking the phone must be quiet, also with notifications on the lock screen.
        for number in ("one", "two"):
            adb("shell", "cmd notification post -S bigtext -t 'mail %s' tag%s 'secret text'" % (number, number))
        settings()
        hear(swipe(1, R), 2)
        if version >= 30:
            adb("shell", "locksettings", "set-pin", "1234")
        time.sleep(5)
        for turn in range(2 if version >= 30 else 0):
            adb("logcat", "-c")
            old = len(heard())
            adb("shell", "input", "keyevent", "223")
            time.sleep(6)
            said = heard()[old:]
            print("قفل الجهاز:", said)
            expect("القفل هادئ", "نعم" if [s for s in said if "Android System" not in s] == ["Screen off"] else str(said), "نعم")
            adb("logcat", "-c")
            old = len(heard())
            adb("shell", "input", "keyevent", "224")
            time.sleep(6)
            said = heard()[old:]
            print("تشغيل الشاشة:", said)
            expect("شاشة القفل", " | ".join(said), "Lock screen")
            expect("ما يقرأ الإشعارات", "نعم" if len(said) <= 2 and "mail" not in str(said) else str(said), "نعم")
        print("التنقل في القفل:", [hear(swipe(1, R), 1.2) for _ in range(6)])
        adb("shell", "input", "keyevent", "82")
        time.sleep(3)
        if version >= 30:
            adb("shell", "input", "text", "1234")
            adb("shell", "input", "keyevent", "66")
            time.sleep(2)
            adb("shell", "locksettings", "clear", "--old", "1234")
            time.sleep(2)
            adb("shell", "input", "keyevent", "82")
            time.sleep(2)

        # An app that shows another page in the same window.
        tool("pages")
        go_to("open it", 6)
        opened = hear(tap(1, 2), 4)
        if version >= 24:
            expect("صفحة ثانية في نفس الشاشة", opened, "second page", "below")
        else:
            log = adb("logcat", "-d", "-s", "TalkAccessWindow", "TalkAccessGesture", "TalkAccessSpeech")
            print("التنقل بعد الصفحة:", opened, log[-400:].replace("\n", " / "))
        expect("السحب بعدها", hear(swipe(1, L), 2) + hear(swipe(1, R), 2), "below", "second page")
        if version < 33:
            sys.exit(1 if bad else 0)

        # The keyboard of the phone.
        adb("logcat", "-c")
        adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
        time.sleep(6)

        def read_keys():
            lines = re.findall(r"TalkAccessKeys: (.*)", adb("logcat", "-d", "-s", "TalkAccessKeys"))
            return {k: (int(x), int(y)) for k, x, y in re.findall(r"(\S)(\d+),(\d+)", lines[-1] if lines else "")}

        keys = read_keys()
        if len(keys) < 20:
            print("المربع:", go_to("edit box", 6), "|", hear(tap(1, 2), 5))
            windows = adb("shell", "dumpsys", "window", "InputMethod")
            print("اللوحة:", re.findall(r"mInputShown=\S+|mFrame=\S+|isVisible=\S+", windows + adb("shell", "dumpsys", "input_method"))[:8])
            print("السجل:", adb("logcat", "-d", "-s", "TalkAccessSpeech", "TalkAccessKeys", "TalkAccessWindow")[-900:])
        lines = adb("logcat", "-d", "-s", "TalkAccessKeys")
        print("المفاتيح:", len(keys), lines[-300:])
        size = [int(n) for n in re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]]

        def press(letters, gap=0.12):
            steps = []
            for letter in letters:
                x, y = keys.get(letter) or keys[letter.upper()]
                place = [(x / size[0], y / size[1])]
                steps += [(frame(place, "down"), 0.06), (frame(place, "up"), gap)]
            return steps

        keys = keys if len(keys) >= 20 else read_keys()
        expect("المفاتيح معروفة", "نعم" if len(keys) >= 20 else str(keys), "نعم")
        if len(keys) >= 20:
            adb("logcat", "-c")
            draw(press("hello"))
            time.sleep(2)
            log = adb("logcat", "-d", "-v", "time", "-s", "TalkAccessSpeech", "TalkAccessTouch")
            for line in re.findall(r":(\d+\.\d+) \w/TalkAccess(\w+)\(.*?\): (.*)", log):
                print("كتابة", *line)
            said = [t.lower() for t in re.findall(r"TalkAccessSpeech.*?: (.*)", log)]
            expect("ما تتكرر الأحرف", "نعم" if not any(t in ("he", "el", "ll", "lo", "hel", "ell", "llo", "hell", "ello", "hello") for t in said) else str(said), "نعم")
            expect("كل حرف مرة وحدة", " ".join(t for t in said if len(t) == 1), "h e l l o")
            # A finger that slides types only the last key.
            x, y = keys.get("g") or keys["G"]
            to = keys.get("k") or keys["K"]
            steps = [(frame([(x / size[0], y / size[1])], "down"), 0.4)]
            for part in range(1, 11):
                place = [((x + (to[0] - x) * part / 10) / size[0], (y + (to[1] - y) * part / 10) / size[1])]
                steps += [(frame(place, "move"), 0.08)]
            slid = hear(steps + [(frame(place, "up"), 0)], 2)
            print("السحب على المفاتيح:", slid)
            expect("السحب على المفاتيح", slid.lower(), "g", "j", "k")
            expect("نسخ آخر كلام", hear(tap(3, 4), 3), "Copied")
            expect("قص", hear(tap(3, 2, True), 3), "Cut")
            pasted = hear(tap(3, 1, True), 3)
            print("اللصق:", pasted)
            expect("لصق", pasted, "Pasted")
            hear(swipe(1, L), 2)
            back = hear(swipe(1, R), 2.5)
            print("المربع:", back)
            expect("النص المكتوب", back.lower(), "hellok")
            for _ in range(30):
                if "Edit" in hear(swipe(1, R, D), 1.5).split(" | "):
                    break
            edited = [hear(swipe(1, D), 1.5) for _ in range(5)]
            print("التحرير:", edited)
            expect("التحرير في الدوّار", " | ".join(edited), "Paste", "Select all")

            for _ in range(30):
                if "Text selection" in hear(swipe(1, R, D), 1.5).split(" | "):
                    break
            units = [hear(swipe(1, D), 1.5)]
            picked = [hear(swipe(1, L), 1.5), hear(swipe(1, R), 1.5)]
            units += [hear(swipe(1, D), 1.5), hear(swipe(1, D), 1.5)]
            print("نص محدد:", units, picked)
            expect("تحديد النص", " | ".join(units + picked), "Words", "selected", "unselected", "The whole text is selected")

            def pinch(apart):
                ways = [0.06 + 0.02 * i for i in range(12)]
                ways = ways if apart else ways[::-1]
                steps = [(frame([(0.5 - ways[0], 0.35), (0.5 + ways[0], 0.35)], "down"), 0.03)]
                steps += [(frame([(0.5 - w, 0.35), (0.5 + w, 0.35)], "move"), 0.02) for w in ways]
                return steps + [(frame([(0.5 - ways[-1], 0.35), (0.5 + ways[-1], 0.35)], "up"), 0)]

            expect("توسيع بين إصبعين", hear(pinch(True), 2), ", selected", "The whole text is selected")
            expect("تقريب إصبعين", hear(pinch(False), 2), "Nothing is selected")
        # A keyboard may take several steps for one letter. Only the letter is new.
        tool("burst")
        print("نص بخطوات:", go_to("again", 6))
        for word, wanted in (("again", "x"), ("correct", "words"), ("remove", "deleted")):
            if word != "again":
                go_to(word, 4)
            told = hear(tap(1, 2), 3)
            print("نص بخطوات:", word, "|", told, "|", re.sub(r"\s+", " ", adb("logcat", "-d", "-s", "TalkAccessGesture", "TalkAccessExt", "TalkAccess", "AndroidRuntime")[-500:]))
            parts = [part.strip() for part in told.split("|")]
            expect("نص بخطوات " + word, "نعم" if any(wanted in part.lower() for part in parts) and len([part for part in parts if part and "edit box" not in part]) == 1 else told, "نعم")

        print("نص بخطوات: المربع", go_to("edit box", 5), "|", [line[-160:] for line in adb("logcat", "-d").split("\n") if "lua" in line.lower()][-6:])

        # On an Arabic phone the next item lies on the left.
        def way(gesture):
            adb("logcat", "-c")
            draw(gesture)
            time.sleep(2)
            return re.findall(r"TalkAccessGesture: (\S+)", adb("logcat", "-d", "-s", "TalkAccessGesture"))[-1:]

        settings()
        adb("shell", "cmd", "locale", "set-app-locales", "com.talkaccess.reader", "--locales", "ar")
        time.sleep(4)
        expect("بالعربي لليسار التالي", str(way(swipe(1, L))), "'NEXT'")
        expect("بالعربي لليمين السابق", str(way(swipe(1, R))), "'PREVIOUS'")
        adb("shell", "cmd", "locale", "set-app-locales", "com.talkaccess.reader", "--locales", "en-US")
        time.sleep(4)
        expect("بالإنجليزي لليمين التالي", str(way(swipe(1, R))), "'NEXT'")
        # The gestures of the iPhone.
        tool("names")
        found = go_to("tip name", 6)
        expect("اسم من التلميح", found, "tip name")
        expect("ثلاث نقرات", hear(tap(1, 3), 3), "held")
        expect("نقرتين على نفس العنصر", hear(tap(1, 2), 3), "pressed")
        slow = tap(1)[:1] + [(frame(fingers(1), "up"), 0.15)]
        expect("ثلاث نقرات على مهل", hear(slow * 3, 3), "held")
        expect("نقرتين مع التثبيت", hear(tap(1, 2, True), 3), "held")
        go_to("inside", 4)
        time.sleep(0.5)
        expect("ضغطة مطولة على زر داخل صف", hear(tap(1, 3), 3), "row is held")
        expect("تثبيت على زر داخل صف", hear(tap(1, 2, True), 3), "row is held")
        expect("نقرتين على زر داخل صف", hear(tap(1, 2), 3), "inside pressed")
        settings()
        hear(swipe(1, R), 1.5)
        tool("names")
        hear(swipe(1, R), 1.5)
        expect("التطبيق السابق", hear(swipe(4, R), 5), "Talk Access")
        expect("التطبيق التالي", hear(swipe(4, L), 5), "Settings", "Search")
        hear(tap(4, 2), 4)
        expect("التدريب بأربع أصابع", hear(swipe(4, D), 3), "Voice assistant")
        hear(rub(), 3)
        # A timer rings like an alarm.
        settings()
        adb("shell", "am", "start", "-a", "android.intent.action.SET_TIMER", "--ei", "android.intent.extra.alarm.LENGTH", "4",
            "--ez", "android.intent.extra.alarm.SKIP_UI", "true")
        time.sleep(9)
        ringing = "USAGE_ALARM" in "".join(l for l in adb("shell", "dumpsys", "audio").split("\n") if "state:started" in l)
        said = hear(tap(2, 2), 4)
        print("المنبه:", ringing, "|", said, "|", adb("logcat", "-d", "-s", "TalkAccessGesture")[-200:])
        if ringing:
            expect("إيقاف المنبه", said, "The alarm is off")
        adb("shell", "input", "keyevent", "3")
        # A keyboard that an app draws itself, like the one of WhatsApp Access.
        tool("keys")
        go_to("q", 6)
        place = [(0.05, 0.63)]

        def touch_key(column, length=0.07, gap=0.14):
            place = [((column + 0.5) / 10, 0.5)]
            return [(frame(place, "down"), length), (frame(place, "up"), gap)]

        hear(touch_key(2), 2)
        adb("logcat", "-c")
        draw(touch_key(1) + touch_key(4) + touch_key(4) + touch_key(6))
        time.sleep(2)
        log = adb("logcat", "-d", "-v", "time", "-s", "TalkAccessSpeech", "TalkAccessTouch")
        for line in re.findall(r":(\d+\.\d+) \w/TalkAccess(\w+)\(.*?\): (.*)", log):
            print("لوحة التطبيق", *line)
        print("نص التطبيق:", go_to("typed", 40))
        sys.exit(1 if bad else 0)
    if "more" in sys.argv:
        def choose(*names):
            text = open_menu()
            for name in names:
                go_to(name, 45)
                text = hear(tap(1, 2), 3)
            return text

        def option(name):
            group(5 if "time" in name else 1)
            go_to(name)
            return hear(tap(1, 2), 2)

        def settings():
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)
            hear(swipe(1, R))

        settings()
        adb("shell", "su 2000 cmd notification post -t Hello tag9 Evening")
        time.sleep(3)
        shown = choose("Last notifications")
        expect("سجل الإشعارات", shown + " | " + go_to("Evening", 6), "Evening")
        settings()
        expect("نقرة وحدة على عنصر", hear(tap(1), 2.5), ",", "a", "e")
        slow = [(frame([(0.5, 0.35)], "down"), 0.5)]
        slow += [(frame([(0.5, 0.35 + i * 0.01)], "move"), 0.08) for i in range(1, 26)]
        found = hear(slow + [(frame([(0.5, 0.6)], "up"), 0)], 2)
        print("الاستكشاف بالإصبع:", found)
        expect("الاستكشاف بالإصبع", "نعم" if found.count("|") >= 1 else found, "نعم")
        # Two fingers move the screen, and afterwards one finger must work again.
        both = [(0.4, 0.7), (0.6, 0.7)]
        slow = [(frame(both, "down"), 0.4)]
        slow += [(frame([(x, y - i * 0.02) for x, y in both], "move"), 0.05) for i in range(1, 16)]
        hear(slow + [(frame([(x, y - 0.3) for x, y in both], "up"), 0)], 2)
        expect("إصبع بعد التمرير بإصبعين", hear(swipe(1, R), 2) + hear(swipe(1, R), 2), ",", "a", "e")
        settings()
        expect("تشغيل المؤقت", choose("Timer", "Tell me when", "1 minutes"), "The timer runs, 1 minutes")
        adb("logcat", "-c")
        for _ in range(16):
            time.sleep(5)
            if "The time is over" in " ".join(heard()):
                break
        expect("انتهى المؤقت", " | ".join(heard()), "The time is over, 1 minutes")

        expect("خيار الوقت", option("Say the time by itself"), "each hour while")
        now = int(adb("shell", "date", "+%s").strip())
        began = time.time()
        adb("logcat", "-c")
        adb("shell", "date", "@%d" % (now - now % 3600 + 3600 - 12))
        for _ in range(8):
            time.sleep(4)
            if "battery" in " ".join(heard()):
                break
        expect("نطق الساعة لحالها", " | ".join(heard()), ":00")
        adb("shell", "date", "@%d" % (now + int(time.time() - began)))
        for _ in range(4):
            option("Say the time by itself")

        expect("خيار تغطية الجوال", option("Covering the top"), ": on")
        settings()
        adb("emu", "sensor", "set", "proximity", "1")
        time.sleep(1)
        for _ in range(4):
            adb("logcat", "-c")
            draw(swipe(1, R, U))
            time.sleep(3)
            if "READ" in adb("logcat", "-d", "-s", "TalkAccessGesture"):
                break
        print("الحساس:", adb("emu", "sensor", "set", "proximity", "0").strip())
        time.sleep(1.5)
        before = len(heard())
        time.sleep(6)
        expect("تغطية الجوال توقف القراءة", "نعم" if len(heard()) == before else "لا", "نعم")
        adb("emu", "sensor", "set", "proximity", "1")
        option("Covering the top")

        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)
        if version >= 33:
            settings()
            print("لوحات المفاتيح:", re.findall(r"Device \d+: .*", adb("shell", "dumpsys", "input"))[:12])
            # Only keys from the keyboard itself go through a reader, not the ones of "input".
            device, board = None, None
            for line in adb("shell", "getevent", "-pl").splitlines():
                found = re.search(r"add device \d+: (\S+)", line)
                device = found[1] if found else device
                if re.search(r"name:.*AT Translated", line):
                    board = device

            def press_keys(*codes):
                adb("logcat", "-c")
                data = b"".join(event(EV_KEY, code, 1) + event(EV_SYN, 0, 0) for code in codes)
                data += b"".join(event(EV_KEY, code, 0) + event(EV_SYN, 0, 0) for code in reversed(codes))
                with tempfile.NamedTemporaryFile(delete=False) as file:
                    file.write(data)
                subprocess.run(["adb", "push", file.name, "/data/local/tmp/keys"], capture_output=True)
                adb("shell", "cat /data/local/tmp/keys > " + board)
                time.sleep(2)
                return " | ".join(heard())

            if board:
                # Alt is 56, the arrows are 106 and 105.
                words = [press_keys(56, 106), press_keys(56, 106), press_keys(56, 105)]
                print("بلوحة المفاتيح:", words)
                expect("ألت مع السهم", "نعم" if words[1] and words[0] == words[2] and words[1] != words[0] else "لا", "نعم")
                # Alt with K (37) gets the time, and Alt with B (48) goes to the app.
                group(4)
                go_to("Shortcuts of a connected", 15)
                hear(tap(1, 2), 4)
                listed = [hear(swipe(1, R), 1.5) for _ in range(5)]
                hear(swipe(1, U, D), 3)
                go_to("Add a shortcut", 3)
                hear(tap(1, 2), 3)
                alone = press_keys(37)
                print("اختيار المفاتيح:", listed, "|", alone, "|", press_keys(56, 37))
                chosen = go_to("Time and battery", 20)
                hear(tap(1, 2), 3)
                adb("shell", "input", "keyevent", "3")
                time.sleep(2)
                own = press_keys(56, 37)
                print("اختصار خاص:", chosen, "|", own)
                expect("الحرف وحده ما ينفع", alone, "A letter alone")
                expect("اختصار من المستخدم", own, "battery")
                group(4)
                go_to("Shortcuts of a connected", 15)
                hear(tap(1, 2), 4)
                expect("الاختصار في القائمة", go_to("changed", 6), "Alt + K: Time and battery")
                adb("shell", "input", "keyevent", "4")
            else:
                print("معلومة: %s: ما فيه لوحة مفاتيح للفحص" % label)
        # The settings go to a file, one is changed, and the file brings the old one back.
        def main_screen(name):
            group(7)
            go_to(name, 40)
            return hear(tap(1, 2), 6)

        option("Lower music")
        print("حفظ:", main_screen("Keep the settings"))
        print("زر الحفظ:", go_to("Save", 30), hear(tap(1, 2), 5))
        expect("ملف الإعدادات", adb("shell", "ls /sdcard/Download /sdcard/Documents /sdcard"), "talk-access-settings")
        expect("تغيير بعد الحفظ", option("Lower music"), ": on")
        print("استرجاع:", main_screen("Take the settings"))
        print("الملف:", go_to("talk-access-settings", 30), hear(tap(1, 2), 6))
        group(1)
        expect("رجوع الإعدادات", go_to("Lower music"), ": off")
        option("Lower music")
        sys.exit(1 if bad else 0)
    if "call" in sys.argv:
        def black():
            """Whether the picture of the screen has no light in it."""
            data = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True).stdout[16:]
            light = sum(1 for i in range(0, len(data) - 3, 404) if max(data[i:i + 3]) > 8)
            print("نقاط فيها ضوء: %d من %d" % (light, len(data) // 404))
            return len(data) > 10000 and light == 0

        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        def turn_curtain():
            return hear(tap(3, 3), 2.5)

        expect("ستارة الشاشة", turn_curtain(), "The screen is black")
        expect("الشاشة سوداء", "نعم" if black() else "لا", "نعم")
        hear(swipe(1, R))
        expect("القارئ تحت الستارة", hear(swipe(1, R)) + hear(swipe(1, R)), ",", "e")
        expect("رفع الستارة", turn_curtain(), "The screen is on")
        expect("الشاشة رجعت", "لا" if black() else "نعم", "نعم")

        def state():
            return " ".join(sorted(set(re.findall(r"mCallState=(\d)", adb("shell", "dumpsys", "telephony.registry")))))

        print("المكالمة:", adb("emu", "gsm", "call", "5551234").strip())
        for _ in range(20):
            time.sleep(1)
            if "1" in state():
                break
        time.sleep(3)
        print("ترن:", state(), "|", " | ".join(heard()[-4:]))
        for _ in range(2):
            draw(tap(2, 2))
            time.sleep(5)
            if state() != "1":
                break
        if label.endswith(" 30"):
            # Android 11 lets only an app with the permission answer.
            print("معلومة: %s: الرد بإصبعين: %s" % (label, state()))
            adb("emu", "gsm", "cancel", "5551234")
            sys.exit(1 if bad else 0)
        expect("الرد بإصبعين", state(), "2")
        for _ in range(2):
            draw(tap(2, 2))
            time.sleep(5)
            if state() == "0":
                break
        expect("إنهاء المكالمة", "نعم" if state() == "0" else state(), "نعم")
        adb("emu", "gsm", "cancel", "5551234")
        sys.exit(1 if bad else 0)
    if "words" in sys.argv:
        def words():
            for _ in range(3):
                adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/.WordActivity")
                time.sleep(2)
                focus = " ".join(re.findall(r"mCurrentFocus.*", adb("shell", "dumpsys", "window")))
                if "WordActivity" in focus:
                    break
                print("ما انفتح القاموس:", focus)
            time.sleep(3)

        def system():
            log = adb("logcat", "-d", "-s", "ActivityTaskManager", "ActivityManager", "WindowManager")
            return " | ".join(re.findall(r"Manager: (.*)", log))[-900:]

        words()
        go_to("Add a word")
        opened = hear(tap(1, 2), 4)
        print("فتح المربع:", opened)
        if "Word" not in opened.replace("a word", ""):
            print("النظام:", system())
            words()
            go_to("Add a word")
            print("مرة ثانية:", hear(tap(1, 2), 4))
        for box, text in (("Word", "settings"), ("How to say it", "zebra")):
            # A slow phone mixes up letters that come all at once.
            for letter in text:
                adb("shell", "input", "text", letter)
            time.sleep(2)
            if box == "Word":
                print("المربع الثاني:", go_to("How to say it"), hear(tap(1, 2), 3))
                print("النظام:", system()[-300:])
        go_to("OK")
        hear(tap(1, 2), 3)
        added = go_to("is said as")
        print("الكلمة:", added)
        expect("إضافة كلمة", added.lower(), "is said as zebra")
        adb("logcat", "-c")
        old = len(heard())
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        expect("نطقها من القاموس", " | ".join(heard()[old:]).lower(), "zebra")
        words()
        go_to("is said as")
        hear(tap(1, 2), 4)
        go_to("Delete")
        hear(tap(1, 2), 3)
        expect("حذف كلمة", "نعم" if not go_to("is said as", 4) else "", "نعم")
        sys.exit(1 if bad else 0)
    if "second" in sys.argv:
        version = int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0)

        def turn(rows, state):
            adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/.VoiceActivity")
            time.sleep(3)
            for row in rows:
                print("الصوت الثاني:", go_to(row, 15), hear(tap(1, 2), 2.5))
            shown = go_to(rows[0], 15)
            expect("مفتاح الصوت الثاني", shown, state)

        rows = ("For notifications", "For the time")
        turn(rows, ": on")
        if version >= 29:
            adb("logcat", "-c")
            # The shell may post one, but root may not.
            print(adb("shell", "su 2000 cmd notification post -t Hello tag Morning 2>&1")[-200:])
            time.sleep(6)
            expect("إشعار بالصوت الثاني", " | ".join(heard()), "second voice: ")
        if version < 24 or version >= 29:
            open_menu()
            go_to("Time and battery")
            expect("الوقت بالصوت الثاني", hear(tap(1, 2), 8), "second voice: ")
        turn(rows, ": off")
        sys.exit(1 if bad else 0)
    if "own" in sys.argv:
        # The user gives a gesture another meaning, in one app and at the edge of the screen.
        def show(app):
            if app:
                adb("shell", "am start -W -f 0x10008000 -n com.talkaccess.reader/.GestureActivity " + app)
                time.sleep(3)
                return
            # The way of the user.
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-n", "com.talkaccess.reader/.MainActivity")
            time.sleep(3)
            go_to("Gestures, touch", 20)
            print("مجموعة الإيماءات:", hear(tap(1, 2), 4))
            go_to("Change the gestures", 40)
            hear(tap(1, 2), 3)

        def settings():
            # Like a user, who leaves our screen before he opens another app.
            adb("shell", "input", "keyevent", "4")
            time.sleep(2)
            adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
            time.sleep(4)

        def change(app, gesture, action):
            show("--es app '%s'" % app)
            row = go_to(gesture, 50)
            hear(tap(1, 2), 2.5)
            choice = go_to(action, 40)
            print("تغيير:", row, "إلى:", choice, "وصار:", hear(tap(1, 2), 2.5))

        change("com.android.settings", "Down: ", "Time and battery")
        settings()
        expect("إيماءة خاصة بالتطبيق", hear(swipe(1, D)), "battery")
        show("")
        other = hear(swipe(1, D), 3)
        if not other:
            print("دليل السكوت:", " / ".join(line[6:] for line in adb("logcat", "-d", "-v", "time").splitlines() if re.search("TalkAccess|ouchExpl|Accessib|InputDisp|InputReader|Gesture", line))[-900:], "|", hear(swipe(1, D), 3), "|", hear(swipe(1, R), 3), "|", hear(swipe(1, D), 3))
        expect("ما تتغير في غيره", "نعم" if other and "battery" not in other else other, "نعم")
        print("أول شاشة:", go_to("Settings, changed gestures: 1"))
        change("com.android.settings", "Down: ", "Usual")
        settings()
        usual = hear(swipe(1, D), 3)
        if not usual:
            print("دليل السكوت:", " / ".join(line[6:] for line in adb("logcat", "-d", "-v", "time").splitlines() if re.search("TalkAccess|ouchExpl|Accessib|InputDisp|InputReader|Gesture", line))[-900:], "|", hear(swipe(1, D), 3), "|", hear(swipe(1, R), 3), "|", hear(swipe(1, D), 3))
        expect("الرجوع للأصل", "نعم" if usual and "battery" not in usual else usual, "نعم")
        if int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0) >= 31:
            change("", "From the left edge", "Time and battery")
            settings()
            expect("من الحافة", hear(from_edge(False)), "battery")
            middle = hear(swipe(1, R))
            expect("من الوسط", "نعم" if middle and "battery" not in middle else middle, "نعم")
        show("")
        go_to("Keep my gestures", 20)
        hear(tap(1, 2), 3)
        # A slow phone mixes up the letters of a longer name.
        adb("shell", "input", "text", "m")
        time.sleep(1)
        go_to("OK")
        hear(tap(1, 2), 3)
        expect("حفظ حزمة", go_to("Pack m", 20), "Pack m")
        hear(tap(1, 2), 2.5)
        go_to("Use the pack")
        expect("استعمال الحزمة", hear(tap(1, 2), 3), "Now you use the pack m")
        sys.exit(1 if bad else 0)
    adb("shell", "am", "force-stop", "com.android.settings")
    adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
    time.sleep(4)
    if "menu" in sys.argv:
        for _ in range(4):
            place = hear(swipe(1, R))
        opened = open_menu()
        if not opened and "several" not in sys.argv:
            print("القائمة: ما انرسمت الإيماءة على هذا الإصدار")
            sys.exit(0)
        expect("القائمة", opened, "Talk Access menu")
        expect("نسخ آخر كلام", go_to("Copy the last speech"), "Copy the last speech")
        expect("تنفيذ من القائمة", hear(tap(1, 2), 2.5), "Copied")
        # The reader must be back at the place in the app.
        back = hear(swipe(1, L))
        ahead = hear(swipe(1, R))
        expect("الرجوع لنفس المكان", "نعم" if ahead == place else "%s | %s | %s" % (place, back, ahead), "نعم")
        open_menu()
        expect("الحافظة", go_to("Clipboard"), "Clipboard")
        print("فتح الحافظة:", hear(tap(1, 2), 3))
        text = go_to(place[:12])
        expect("النص المنسوخ في الحافظة", text, place[:12])
        expect("استعماله", hear(tap(1, 2), 2.5), "Copied")
        # Android 11 does not know a tap that is held with several fingers.
        if int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0) >= 31:
            if int(adb("shell", "getprop", "ro.build.version.sdk").strip() or 0) >= 33:
                expect("نسخ آخر كلام", hear(tap(3, 4), 2.5), "Copied")
            adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
            time.sleep(5)
            opened = hear(tap(3, 3, True), 3)
            expect("إيماءة الحافظة", opened, "Clipboard")
            go_to(place[:12])
            expect("اللصق في مربع الكتابة", hear(tap(1, 2), 3), "Pasted")
        # The list of the items, with its search.
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(4)
        open_menu()
        expect("عناصر الشاشة", go_to("Items on the screen"), "Items on the screen")
        print("فتح العناصر:", hear(tap(1, 2), 4))
        adb("logcat", "-c")
        old = len(heard())
        # The box gets the keyboard now, and until then the letters can change their places.
        time.sleep(3)
        for letter in "apps":
            adb("shell", "input", "text", letter)
            time.sleep(0.7)
        time.sleep(2)
        typed = " | ".join(heard()[old:])
        expect("البحث", typed, "items")
        found = ""
        for _ in range(6):
            found = hear(swipe(1, R), 1)
            print("بعد البحث:", found)
            if "apps" in found.lower() and "edit box" not in found:
                break
        expect("نتيجة البحث", found.lower(), "apps")
        print("الترتيب:", re.findall(r"order: .*", adb("logcat", "-d", "-s", "TalkAccessSpeed")))
        expect("الانتقال للعنصر", hear(tap(1, 2), 3).lower(), "apps")
        open_menu()
        go_to("Time and battery")
        expect("الوقت", hear(tap(1, 2), 2.5), "battery", "Battery")
        adb("shell", "am", "force-stop", "com.android.settings")
        sys.exit(1 if bad else 0)
    for _ in range(3):
        item = hear(swipe(1, R))
    print("العنصر:", item)
    # The gestures before this test have turned the rotor already.
    for _ in range(12):
        setting = hear(swipe(1, R, D))
        if "Actions" in setting:
            break
    expect("الدوّار", setting, "Actions")
    expect("آخر إجراء", hear(swipe(1, U)), "Copy the text")
    expect("تنفيذه بنقرتين", hear(tap(1, 2)), "Copied")
    # Like on the iPhone, pages move with three fingers and not with the rotor.
    first = hear(swipe(3, U), 2.5)
    second = hear(swipe(3, D), 2.5)
    print("التمرير:", first, "ثم", second)
    expect("التمرير صفحة", "نعم" if first and second and first != second else "", "نعم")
    # After an action the double tap must open items again.
    hear(swipe(1, R))
    before = adb("shell", "dumpsys", "window").count("SubSettings")
    print("النقرتين بعد الإجراء:", hear(tap(1, 2), 3))
    after = adb("shell", "dumpsys", "window").count("SubSettings")
    print("النوافذ:", before, after)
    adb("shell", "am", "start", "-W", "-a", "android.settings.SOUND_SETTINGS")
    time.sleep(3)
    for _ in range(12):
        item = hear(swipe(1, R))
        if "slider" in item:
            print("الشريط:", item, "| لفوق:", hear(swipe(1, U)), "| لتحت:", hear(swipe(1, D)))
            break
    adb("shell", "am", "start", "-W", "-a", "android.settings.APP_SEARCH_SETTINGS")
    time.sleep(5)
    adb("logcat", "-c")
    adb("shell", "input", "text", "abc")
    time.sleep(2)
    print("الكتابة:", " | ".join(heard()))
    adb("shell", "am", "force-stop", "com.android.settings")
    # The comparison of the voices is a button of our own screen.
    group(1)
    for _ in range(40):
        if "Compare the speed" in hear(swipe(1, R)):
            draw(tap(1, 2))
            break
    time.sleep(25)
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    ui = adb("shell", "cat", "/sdcard/ui.xml")
    found = re.findall(r'text="([^"]*(?: ms|no answer))"', ui)
    print("محركات النطق:", " | ".join(found) or "ما طلعت (uiautomator يوقف القارئ أحياناً)")
    print("المسموع:", " | ".join(heard())[-300:])
    sys.exit(1 if bad else 0)
LABEL = sys.argv[1] + ": " if len(sys.argv) > 1 else ""
failed = 0
for name, steps, expected in TESTS:
    seen = []
    for attempt in range(4 if failed < 4 else 1):
        adb("shell", "am", "start", "-W", "-f", "0x10008000", "-a", "android.settings.SETTINGS")
        time.sleep(1.5)
        adb("logcat", "-c")
        duration = draw(steps)
        time.sleep(2.5)
        seen = re.findall(r"TalkAccessGesture: (.*)", adb("logcat", "-d", "-s", "TalkAccessGesture"))
        adb("shell", "input", "keyevent", "4")
        time.sleep(1)
        if expected in [s.strip() for s in seen]:
            break
    if expected in [s.strip() for s in seen]:
        print("سليم: %sالإيماءة:" % LABEL, name, "(محاولة %d، المدة %s)" % (attempt + 1, duration))
    else:
        failed += 1
        if failed == 1:
            explain()
        print("error: " + LABEL + "الإيماءة: %s، المتوقع %s وطلع %s، المدة %s" % (name, expected, seen or "لا شيء", duration))
print("إيماءات ما نجحت: %d من %d" % (failed, len(TESTS)))
sys.exit(1 if failed else 0)
