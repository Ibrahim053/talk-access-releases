/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The gestures that the user has changed, for all apps or for one app, and the packs in which he
 * keeps them. Used on the main thread only.
 */
final class Schemes {

  /** The scheme for all apps. */
  static final String ALL = "";

  /** Opens an app: APP:package. */
  static final String APP = "APP:";

  /** Runs an extension: RUN:PLUGIN/name. */
  static final String RUN = "RUN:";

  /** The swipes from the edges have numbers that Android does not use. */
  static final int EDGE_LEFT = 9001;

  static final int EDGE_RIGHT = 9002;

  /** In the order of the names in the array gesture_names. */
  private static final int[] IDS = {
    AccessibilityService.GESTURE_SWIPE_RIGHT,
    AccessibilityService.GESTURE_SWIPE_LEFT,
    AccessibilityService.GESTURE_SWIPE_UP,
    AccessibilityService.GESTURE_SWIPE_DOWN,
    AccessibilityService.GESTURE_SWIPE_UP_AND_DOWN,
    AccessibilityService.GESTURE_SWIPE_DOWN_AND_UP,
    AccessibilityService.GESTURE_SWIPE_LEFT_AND_RIGHT,
    AccessibilityService.GESTURE_SWIPE_RIGHT_AND_LEFT,
    AccessibilityService.GESTURE_SWIPE_UP_AND_RIGHT,
    AccessibilityService.GESTURE_SWIPE_UP_AND_LEFT,
    AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT,
    AccessibilityService.GESTURE_SWIPE_DOWN_AND_LEFT,
    AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP,
    AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN,
    AccessibilityService.GESTURE_SWIPE_LEFT_AND_UP,
    AccessibilityService.GESTURE_SWIPE_LEFT_AND_DOWN,
    // From here on Android 11.
    AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP,
    AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP,
    AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP,
    AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP,
    AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP,
    AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP,
    AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP,
    AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP,
    AccessibilityService.GESTURE_4_FINGER_TRIPLE_TAP,
    AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT,
    AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT,
    AccessibilityService.GESTURE_3_FINGER_SWIPE_UP,
    AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN,
    AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT,
    AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT,
    AccessibilityService.GESTURE_4_FINGER_SWIPE_UP,
    AccessibilityService.GESTURE_4_FINGER_SWIPE_DOWN,
    // From here on Android 12.
    AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP_AND_HOLD,
    AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP_AND_HOLD,
    AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD,
    AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP_AND_HOLD,
    AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP_AND_HOLD,
    AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP_AND_HOLD,
    EDGE_LEFT,
    EDGE_RIGHT,
    // From here on Android 13, with our own understanding of the fingers.
    Touches.TURN_RIGHT,
    Touches.TURN_LEFT,
    Touches.SCRUB,
    Touches.FROM_BOTTOM,
    Touches.FROM_BOTTOM_LONG,
    Touches.FROM_TOP,
    Touches.FROM_TOP_LONG,
    Touches.TWO_FINGERS_FOUR_TAPS,
    Touches.FOUR_FINGERS_TAP_TOP,
    Touches.FOUR_FINGERS_TAP_BOTTOM,
    AccessibilityService.GESTURE_2_FINGER_SWIPE_UP,
    AccessibilityService.GESTURE_2_FINGER_SWIPE_DOWN,
    AccessibilityService.GESTURE_2_FINGER_SWIPE_LEFT,
    AccessibilityService.GESTURE_2_FINGER_SWIPE_RIGHT,
    Touches.THREE_FINGERS_FOUR_TAPS,
    Touches.ONE_FINGER_THREE_TAPS
  };

  private static final int WITH_ONE_FINGER = 16;
  private static final int BEFORE_ANDROID_12 = 33;
  private static final int BEFORE_ANDROID_13 = 41;
  private static final int LONGEST_TEXT = 100_000;
  private static final int LONGEST_NAME = 60;

  private static final String APPS = "apps";
  private static final String PACKS = "packs";
  private static final String GESTURES = "gestures";
  private static final String MARK = "talkaccess";

  private static Schemes instance;

  private final SharedPreferences stored;
  private final Map<String, Map<Integer, String>> apps;
  private final Map<String, Map<Integer, String>> packs;
  private Runnable listener;

  private Schemes(Context context) {
    stored = Store.settings(context, GESTURES);
    apps = read(stored.getString(APPS, "{}"));
    packs = read(stored.getString(PACKS, "{}"));
  }

  static synchronized Schemes get(Context context) {
    if (instance == null) {
      instance = new Schemes(context.getApplicationContext());
    }
    return instance;
  }

  /** The gestures of this phone. Each has its name at the same place in gesture_names. */
  static int[] ids() {
    int count =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ? IDS.length
            : Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? BEFORE_ANDROID_13
            : Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? BEFORE_ANDROID_12 : WITH_ONE_FINGER;
    return java.util.Arrays.copyOf(IDS, count);
  }

  /** The place of the gesture among the names, or -1. */
  static int place(int gesture, int edge) {
    for (int i = 0; i < IDS.length; i++) {
      if (IDS[i] == (edge == 0 ? gesture : edge)) {
        return i;
      }
    }
    return -1;
  }

  void listen(Runnable listener) {
    this.listener = listener;
  }

  /**
   * What the user wants, or null when he has not changed this gesture.
   *
   * @param edge the number of the edge where the swipe began, or 0
   */
  String find(String app, int gesture, int edge) {
    if (apps.isEmpty()) {
      return null;
    }
    Map<Integer, String> own = app.isEmpty() ? null : apps.get(app);
    Map<Integer, String> all = apps.get(ALL);
    String action = edge == 0 ? null : find(own, all, edge);
    return action == null ? find(own, all, gesture) : action;
  }

  private static String find(Map<Integer, String> own, Map<Integer, String> all, int gesture) {
    String action = own == null ? null : own.get(gesture);
    return action == null && all != null ? all.get(gesture) : action;
  }

  boolean usesEdges() {
    for (Map<Integer, String> scheme : apps.values()) {
      if (scheme.containsKey(EDGE_LEFT) || scheme.containsKey(EDGE_RIGHT)) {
        return true;
      }
    }
    return false;
  }

  /** The apps that have their own gestures. */
  List<String> apps() {
    List<String> names = new ArrayList<>(apps.keySet());
    names.remove(ALL);
    return names;
  }

  int count(String app) {
    Map<Integer, String> scheme = apps.get(app);
    return scheme == null ? 0 : scheme.size();
  }

  String action(String app, int gesture) {
    Map<Integer, String> scheme = apps.get(app);
    return scheme == null ? null : scheme.get(gesture);
  }

  /** An action of null gives the gesture back its usual meaning. */
  void set(String app, int gesture, String action) {
    Map<Integer, String> scheme = apps.get(app);
    if (scheme == null) {
      scheme = new HashMap<>();
    }
    if (action == null) {
      scheme.remove(gesture);
    } else {
      scheme.put(gesture, action);
    }
    if (scheme.isEmpty()) {
      apps.remove(app);
    } else {
      apps.put(app, scheme);
    }
    save();
  }

  /** Gives all gestures with this action another one, or their usual one again. */
  void replace(String action, String newAction) {
    List<Map<Integer, String>> all = new ArrayList<>(apps.values());
    all.addAll(packs.values());
    for (Map<Integer, String> scheme : all) {
      for (Integer gesture : new ArrayList<>(scheme.keySet())) {
        if (action.equals(scheme.get(gesture))) {
          if (newAction == null) {
            scheme.remove(gesture);
          } else {
            scheme.put(gesture, newAction);
          }
        }
      }
    }
    save();
  }

  void clear(String app) {
    apps.remove(app);
    save();
  }

  // ---------------------------------------------------------------- packs

  List<String> packs() {
    List<String> names = new ArrayList<>(packs.keySet());
    Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
    return names;
  }

  /** All gestures as they were at first. The kept packs stay. */
  void reset() {
    apps.clear();
    save();
  }

  /** Keeps the gestures for all apps under a name. An older pack with this name is replaced. */
  void keep(String name) {
    Map<Integer, String> now = apps.get(ALL);
    packs.put(shortName(name), now == null ? new HashMap<>() : new HashMap<>(now));
    save();
  }

  void use(String name) {
    Map<Integer, String> pack = packs.get(name);
    if (pack == null || pack.isEmpty()) {
      apps.remove(ALL);
    } else {
      apps.put(ALL, new HashMap<>(pack));
    }
    save();
  }

  void delete(String name) {
    packs.remove(name);
    save();
  }

  /** The pack as a text that can be sent to somebody. */
  String share(String name) {
    try {
      Map<Integer, String> pack = packs.get(name);
      return new JSONObject()
          .put(MARK, GESTURES)
          .put("name", name)
          .put(GESTURES, toJson(pack == null ? new HashMap<>() : pack))
          .toString();
    } catch (JSONException e) {
      return "";
    }
  }

  /** Takes a pack that somebody has sent. Returns its name, or null when the text is not one. */
  String take(CharSequence text) {
    if (text == null || text.length() > LONGEST_TEXT) {
      return null;
    }
    try {
      JSONObject shared = new JSONObject(text.toString());
      if (!GESTURES.equals(shared.optString(MARK))) {
        return null;
      }
      Map<Integer, String> known = new HashMap<>();
      Map<Integer, String> scheme = toMap(shared.getJSONObject(GESTURES));
      for (int id : IDS) {
        String action = scheme.get(id);
        if (action != null && (action.startsWith(APP) || action.startsWith(RUN) || Gesture.named(action) != null)) {
          known.put(id, action);
        }
      }
      String base = shortName(shared.optString("name").trim());
      base = base.isEmpty() ? "1" : base;
      String name = base;
      for (int i = 2; packs.containsKey(name); i++) {
        name = base + " " + i;
      }
      packs.put(name, known);
      save();
      return name;
    } catch (JSONException e) {
      return null;
    }
  }

  private static String shortName(String name) {
    return name.length() > LONGEST_NAME ? name.substring(0, LONGEST_NAME) : name;
  }

  // ---------------------------------------------------------------- the store

  /** After a backup was taken. */
  void reload() {
    apps.clear();
    apps.putAll(read(stored.getString(APPS, "{}")));
    packs.clear();
    packs.putAll(read(stored.getString(PACKS, "{}")));
    if (listener != null) {
      listener.run();
    }
  }

  private void save() {
    stored.edit().putString(APPS, write(apps)).putString(PACKS, write(packs)).apply();
    if (listener != null) {
      listener.run();
    }
  }

  private static String write(Map<String, Map<Integer, String>> schemes) {
    try {
      JSONObject all = new JSONObject();
      for (Map.Entry<String, Map<Integer, String>> scheme : schemes.entrySet()) {
        all.put(scheme.getKey(), toJson(scheme.getValue()));
      }
      return all.toString();
    } catch (JSONException e) {
      return "{}";
    }
  }

  private static Map<String, Map<Integer, String>> read(String text) {
    Map<String, Map<Integer, String>> schemes = new HashMap<>();
    try {
      JSONObject all = new JSONObject(text);
      for (Iterator<String> names = all.keys(); names.hasNext(); ) {
        String name = names.next();
        schemes.put(name, toMap(all.getJSONObject(name)));
      }
    } catch (JSONException e) {
      schemes.clear();
    }
    return schemes;
  }

  private static JSONObject toJson(Map<Integer, String> scheme) throws JSONException {
    JSONObject json = new JSONObject();
    for (Map.Entry<Integer, String> entry : scheme.entrySet()) {
      json.put(String.valueOf(entry.getKey()), entry.getValue());
    }
    return json;
  }

  private static Map<Integer, String> toMap(JSONObject json) {
    Map<Integer, String> scheme = new HashMap<>();
    for (Iterator<String> keys = json.keys(); keys.hasNext(); ) {
      String key = keys.next();
      if (key.matches("\\d{1,6}")) {
        scheme.put(Integer.parseInt(key), json.optString(key));
      }
    }
    return scheme;
  }
}
