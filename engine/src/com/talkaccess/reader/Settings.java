/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The choices of the user, kept in memory so that reading one costs nothing. */
final class Settings implements SharedPreferences.OnSharedPreferenceChangeListener {

  static final String RATE = "rate";
  static final String VOICE = "voice";

  /** How high the voice is, in percent. */
  static final String PITCH = "pitch";

  /** Which pictures swiping stops at. 0: all, 1: the ones with a description, 2: none. */
  static final String IMAGES = "stop_at_images";
  static final String MOVEMENT = "movement";
  static final String SOUNDS = "sounds";

  static final String ECHO = "echo";
  static final String NOTIFICATIONS = "notifications";

  static final String AUTO_UPDATE = "auto_update";

  static final String MARKS = "marks";
  static final String KINDS = "say_kinds";
  static final String ROWS = "say_rows";
  static final String HINTS = "say_hints";

  /** No hints at all, whatever else is chosen, and also not the ones that apps write. */
  static final String NO_HINTS = "no_hints";

  /** Whether an item with actions of its own says so. */
  static final String ACTIONS = "say_actions";

  /** The sound of the reader before a notification. */
  static final String NOTICE_SOUND = "notice_sound";
  static final String CAPITALS = "say_capitals";
  static final String PHONETIC = "say_phonetic";
  static final String KEYS = "key_mode";
  static final int KEYS_LIFT = 0;
  static final int KEYS_DOUBLE = 1;

  /** A key types at once, without being heard first. */
  static final int KEYS_DIRECT = 2;
  static final String SKIP_NAMELESS = "skip_nameless";
  static final String GROUPED = "grouped";
  static final String CAPTIONS = "captions";
  static final String BIG_FRAME = "big_frame";

  /** How long a second tap can wait. */
  static final String TAP_PAUSE = "tap_pause";

  /** The apps that have some settings of their own, and which settings these can be. */
  private static final String OWN_APPS = "own_apps";

  private static final Set<String> PER_APP =
      new HashSet<>(Arrays.asList("rate", "marks", "say_hints", "say_kinds", "echo", "say_rows"));
  static final String THIRD_TAP = "third_tap";
  static final String SIDE_KEY = "side_key";
  static final String TESTS = "test_versions";
  static final String SELECT_DELAY = "select_delay";
  static final String SHAKE_UNDO = "shake_undo";
  static final String WRAP = "wrap";

  /** How the window of a long text divides it, and the mark that the user has chosen for it. */
  static final String PART_SIZE = "part_size";

  static final String PART_MARK = "part_mark";
  static final String SOUND_PACK = "sound_pack";
  static final String SOUND_PACK_CHANGE = "sound_pack_change";

  /** Where the rotor stands when the user comes into an app: "app=number" on each line. */
  private static final String STARTS = "rotor_starts";

  static final int START_USUAL = 0;
  static final int START_ACTIONS = 1;
  static final int START_MAIN = 2;
  static final String UPRIGHT = "keep_upright";
  static final String SOUND_LEVEL = "sound_level";
  static final String VIBRATE = "vibrate";
  static final String STATUS = "say_status";
  static final String BY_SCRIPT = "language_by_script";

  /** The apps that get the fingers as they are, one name on each line. */
  static final String DIRECT = "direct_touch";

  static final String ROTOR = "rotor";
  static final String LAYOUT = "layout";
  static final String OWN_TOUCH = "own_touch";
  static final String VOICE_AUTO = "voice_auto";
  static final String VOICE_FAST = "voice_fast";
  static final int LIKE_IPHONE = 0;
  static final int LIKE_JIESHUO = 1;
  static final String SAY_TIME = "say_time";
  static final String LOWER = "lower_others";
  static final String COVER = "cover_stops";
  static final String SHAKE = "shake_stops";

  static final int ECHO_LETTERS = 0;
  static final int ECHO_WORDS = 1;
  static final int ECHO_BOTH = 2;
  static final int ECHO_NOTHING = 3;

  static final int RIGHT_IS_NEXT = 0;
  static final int LEFT_IS_NEXT = 1;
  static final int DOWN_IS_NEXT = 2;

  private static Settings instance;

  final SharedPreferences stored;
  volatile int rate;
  volatile int pitch;
  volatile int images;
  volatile int movement;
  volatile int echo;

  /** 0: the voice decides about marks, 1: the ones that are rare in a text, 2: all of them. */
  volatile int marks;

  volatile boolean kinds;
  volatile boolean rows;
  volatile boolean hints;
  volatile boolean noHints;
  volatile boolean sayActions;
  volatile boolean noticeSound;
  volatile boolean capitals;
  volatile boolean phonetic;

  /** One of the numbers in Timers. */
  volatile int sayTime;

  /** The names of the settings in the rotor, or empty for all of them. */
  volatile String rotor;

  volatile int layout;
  volatile boolean vibrate;

  /** Whether a key types when the finger is lifted, or with a double tap. */
  volatile int keys;

  volatile boolean upright;
  volatile boolean thirdTap;
  volatile boolean grouped;
  volatile boolean sideKey;

  /** Whether swiping on at the end goes to the other end. */
  volatile boolean wrap;

  volatile int partSize;
  volatile String partMark = ",";

  /** The name of the sound pack, or empty for the sounds of the reader. */
  volatile String soundPack = "";

  /** Goes up when a sound in a pack is changed. */
  volatile int soundPackChange;
  private volatile Map<String, Integer> starts = new HashMap<>();
  volatile boolean captions;
  volatile boolean bigFrame;
  volatile int tapPause;

  /** 0: at once, 1 to 3: a finger must stay longer before an item is chosen. */
  volatile int selectDelay;

  volatile boolean shakeUndo;
  private volatile Set<String> ownApps = new HashSet<>();
  private volatile String here = "";
  volatile boolean skipNameless;

  /** 0: medium, 1: quiet, 2: loud. */
  volatile int soundLevel;

  /** Says when the screen turns, and what the charger does. */
  volatile boolean status;

  volatile boolean byScript;
  private volatile Set<String> direct = new HashSet<>();

  /** Our own understanding of the fingers, from Android 13 on. */
  volatile boolean ownTouch;

  /** The reader looks for the fastest voice by itself. */
  volatile boolean voiceAuto;

  volatile boolean lowerOthers;
  volatile boolean coverStops;
  volatile boolean shakeStops;
  volatile boolean notifications;
  volatile boolean autoUpdate;
  volatile boolean sounds;
  volatile String voice;

  private Settings(Context context) {
    stored = Store.settings(context, "settings");
    stored.registerOnSharedPreferenceChangeListener(this);
    onSharedPreferenceChanged(stored, null);
  }

  static synchronized Settings get(Context context) {
    if (instance == null) {
      instance = new Settings(context.getApplicationContext());
    }
    return instance;
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences changed, String key) {
    reload();
  }

  void reload() {
    ownApps = new HashSet<>(Arrays.asList(text(OWN_APPS).split("\n")));
    ownApps.remove("");
    rate = Math.max(30, Math.min(600, number(RATE, 100)));
    pitch = Math.max(50, Math.min(200, number(PITCH, 100)));
    images = choice(IMAGES, 3);
    // Arabic goes from the right to the left, so the next item lies on the left.
    boolean arabic = java.util.Locale.getDefault().getLanguage().equals("ar");
    movement = arabic && !stored.contains(MOVEMENT) ? LEFT_IS_NEXT : choice(MOVEMENT, 3);
    echo = choice(ECHO, 4);
    marks = choice(MARKS, 3);
    sayTime = choice(SAY_TIME, 5);
    kinds = isOn(KINDS);
    rows = isOn(ROWS);
    noHints = isOn(NO_HINTS);
    hints = isOn(HINTS) && !noHints;
    sayActions = isOn(ACTIONS) && !noHints;
    noticeSound = isOn(NOTICE_SOUND);
    capitals = isOn(CAPITALS);
    phonetic = isOn(PHONETIC);
    lowerOthers = isOn(LOWER);
    rotor = text(ROTOR);
    layout = choice(LAYOUT, 2);
    vibrate = isOn(VIBRATE);
    keys = choice(KEYS, 3);
    upright = isOn(UPRIGHT);
    thirdTap = isOn(THIRD_TAP);
    grouped = isOn(GROUPED);
    sideKey = isOn(SIDE_KEY);
    wrap = isOn(WRAP);
    partSize = stored.contains(PART_SIZE) ? choice(PART_SIZE, 6) : Pieces.LINES;
    partMark = text(PART_MARK).isEmpty() ? "," : text(PART_MARK);
    soundPack = text(SOUND_PACK);
    soundPackChange = number(SOUND_PACK_CHANGE, 0);
    Map<String, Integer> found = new HashMap<>();
    for (String line : text(STARTS).split("\n")) {
      int mark = line.lastIndexOf('=');
      if (mark > 0) {
        found.put(line.substring(0, mark), line.endsWith("2") ? START_MAIN : START_ACTIONS);
      }
    }
    starts = found;
    captions = isOn(CAPTIONS);
    bigFrame = isOn(BIG_FRAME);
    tapPause = choice(TAP_PAUSE, 3);
    selectDelay = choice(SELECT_DELAY, 4);
    shakeUndo = isOn(SHAKE_UNDO);
    skipNameless = isOn(SKIP_NAMELESS);
    soundLevel = choice(SOUND_LEVEL, 3);
    status = isOn(STATUS);
    byScript = isOn(BY_SCRIPT);
    direct = new HashSet<>(Arrays.asList(text(DIRECT).split("\n")));
    ownTouch = isOn(OWN_TOUCH);
    voiceAuto = isOn(VOICE_AUTO);
    coverStops = isOn(COVER);
    shakeStops = isOn(SHAKE);
    notifications = stored.getBoolean(NOTIFICATIONS, true);
    autoUpdate = stored.getBoolean(AUTO_UPDATE, true);
    sounds = stored.getBoolean(SOUNDS, true);
    String chosen = text(VOICE);
    voice = chosen.isEmpty() && voiceAuto ? text(VOICE_FAST) : chosen;
  }

  /** The app in front. It can have some settings of its own. */
  void setApp(String app) {
    if (!app.equals(here)) {
      here = app;
      if (!ownApps.isEmpty()) {
        reload();
      }
    }
  }

  int rotorStart(String app) {
    Integer start = starts.get(app);
    return start == null ? START_USUAL : start;
  }

  void setRotorStart(String app, int start) {
    Map<String, Integer> all = new HashMap<>(starts);
    all.put(app, start);
    StringBuilder lines = new StringBuilder();
    for (Map.Entry<String, Integer> one : all.entrySet()) {
      if (one.getValue() != START_USUAL) {
        lines.append(one.getKey()).append('=').append(one.getValue()).append('\n');
      }
    }
    starts = all;
    stored.edit().putString(STARTS, lines.toString()).apply();
  }

  boolean hasOwn(String app) {
    return ownApps.contains(app);
  }

  /** Returns whether the app has settings of its own now. */
  boolean toggleOwn(String app) {
    Set<String> apps = new HashSet<>(ownApps);
    SharedPreferences.Editor edit = stored.edit();
    boolean on = !apps.remove(app);
    if (on) {
      apps.add(app);
    } else {
      for (String key : PER_APP) {
        edit.remove(key + "@" + app);
      }
    }
    edit.putString(OWN_APPS, String.join("\n", apps)).apply();
    here = app;
    reload();
    return on;
  }

  /** Where a changed setting is kept now. */
  String write(String key) {
    return PER_APP.contains(key) && ownApps.contains(here) ? key + "@" + here : key;
  }

  private String read(String key) {
    String own = write(key);
    return stored.contains(own) ? own : key;
  }

  /** A backup can come from anywhere, so a wrong number must not break the reader. */
  private int number(String key, int usual) {
    try {
      return stored.getInt(read(key), usual);
    } catch (ClassCastException e) {
      return usual;
    }
  }

  boolean isDirect(String app) {
    return !app.isEmpty() && direct.contains(app);
  }

  boolean hasDirect() {
    for (String app : direct) {
      if (!app.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  void endDirect() {
    direct = new HashSet<>();
    stored.edit().remove(DIRECT).apply();
  }

  /** Returns whether the app gets the fingers now. */
  boolean toggleDirect(String app) {
    Set<String> apps = new HashSet<>(direct);
    boolean on = !apps.remove(app);
    if (on) {
      apps.add(app);
    }
    apps.remove("");
    direct = apps;
    StringBuilder names = new StringBuilder();
    for (String name : apps) {
      names.append(names.length() > 0 ? "\n" : "").append(name);
    }
    stored.edit().putString(DIRECT, names.toString()).apply();
    return on;
  }

  private String text(String key) {
    try {
      return stored.getString(key, "");
    } catch (ClassCastException e) {
      return "";
    }
  }

  private int choice(String key, int count) {
    int choice = number(key, 0);
    return choice >= 0 && choice < count ? choice : 0;
  }

  /** For the details of the speech. */
  boolean isOn(String key) {
    boolean usual =
        !key.equals(ROWS) && !key.equals(HINTS) && !key.equals(COVER) && !key.equals(SHAKE)
            && !key.equals(VIBRATE) && !key.equals(BY_SCRIPT) && !key.equals(GROUPED)
            && !key.equals(CAPTIONS) && !key.equals(WRAP) && !key.equals(TESTS)
            && !key.equals(BIG_FRAME) && !key.equals(NO_HINTS);
    try {
      return stored.getBoolean(read(key), usual);
    } catch (ClassCastException e) {
      return usual;
    }
  }

  void setPitch(int percent) {
    pitch = Math.max(50, Math.min(200, percent));
    stored.edit().putInt(write(PITCH), pitch).apply();
  }

  void setRate(int percent) {
    rate = Math.max(30, Math.min(600, percent));
    stored.edit().putInt(write(RATE), rate).apply();
  }
}
