/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The keys of a connected keyboard to which the user gave another meaning. A shortcut is a text
 * such as "3:48": which of Alt (1), Ctrl (2), Shift (4) and Windows (8) are down, and the key.
 */
final class Shortcuts {

  interface Taker {
    /** Gets what the user has pressed, or null when a key is missing in it. */
    void onKeys(String shortcut);
  }

  /** While the user chooses keys, they do nothing else. */
  static volatile Taker taker;

  private static final int ALT = 1;
  private static final int CTRL = 2;
  private static final int SHIFT = 4;
  private static final int META = 8;

  /** In the order of the array key_names. */
  private static final int[] NAMED = {
    KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ESCAPE,
    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
    KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
    KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_INSERT
  };

  private Shortcuts() {}

  private static SharedPreferences stored(Context context) {
    return Store.settings(context, "keys");
  }

  static String of(KeyEvent event) {
    return of(
        (event.isAltPressed() ? ALT : 0) | (event.isCtrlPressed() ? CTRL : 0)
            | (event.isShiftPressed() ? SHIFT : 0) | (event.isMetaPressed() ? META : 0),
        event.getKeyCode());
  }

  private static String of(int with, int code) {
    int key = code == KeyEvent.KEYCODE_NUMPAD_ENTER ? KeyEvent.KEYCODE_ENTER : code;
    return with + ":" + key;
  }

  private static int with(String shortcut) {
    return Integer.parseInt(shortcut.substring(0, shortcut.indexOf(':')));
  }

  private static int code(String shortcut) {
    return Integer.parseInt(shortcut.substring(shortcut.indexOf(':') + 1));
  }

  /** Letters alone are for writing. The keys F1 to F12 may also stand alone. */
  private static boolean isPossible(KeyEvent event) {
    int code = event.getKeyCode();
    return event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed()
        || code >= KeyEvent.KEYCODE_F1 && code <= KeyEvent.KEYCODE_F12;
  }

  /** What the user wants from these keys, or null when he has not changed them. */
  static String find(Context context, KeyEvent event) {
    return isPossible(event) ? stored(context).getString(of(event), null) : null;
  }

  static String action(Context context, String shortcut) {
    return stored(context).getString(shortcut, null);
  }

  static void set(Context context, String shortcut, String action) {
    SharedPreferences.Editor editor = stored(context).edit();
    if (action == null) {
      editor.remove(shortcut);
    } else {
      editor.putString(shortcut, action);
    }
    editor.apply();
  }

  static void clear(Context context) {
    stored(context).edit().clear().apply();
  }

  /** Returns whether the key was for the screen that waits for keys. */
  static boolean take(KeyEvent event) {
    Taker waiting = taker;
    if (waiting == null || KeyEvent.isModifierKey(event.getKeyCode())) {
      return false;
    }
    if (!isPossible(event)) {
      // Escape and the back key close the question. The others are refused.
      if (event.getKeyCode() == KeyEvent.KEYCODE_BACK
          || event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE
          || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP
          || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN
          || event.getKeyCode() == KeyEvent.KEYCODE_POWER) {
        return false;
      }
      if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
        waiting.onKeys(null);
      }
      return true;
    }
    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
      waiting.onKeys(of(event));
    }
    return true;
  }

  /** What these keys do when the user has not changed them, or null. */
  static Gesture usual(String shortcut) {
    return usual(with(shortcut), code(shortcut));
  }

  private static Gesture usual(int with, int code) {
    int state =
        ((with & ALT) != 0 ? KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON : 0)
            | ((with & CTRL) != 0 ? KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON : 0)
            | ((with & SHIFT) != 0 ? KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON : 0)
            | ((with & META) != 0 ? KeyEvent.META_META_ON | KeyEvent.META_META_LEFT_ON : 0);
    return Keys.usual(new KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, state));
  }

  /** The changed ones first, and then everything that the reader has by itself. */
  static List<String> all(Context context) {
    List<String> found = new ArrayList<>(stored(context).getAll().keySet());
    Collections.sort(found);
    for (int with : new int[] {ALT, ALT | SHIFT, ALT | CTRL, ALT | CTRL | SHIFT}) {
      for (int code = KeyEvent.KEYCODE_0; code <= KeyEvent.KEYCODE_F12; code++) {
        Gesture usual = code == KeyEvent.KEYCODE_NUMPAD_ENTER ? null : usual(with, code);
        // With Shift many keys do the same as without.
        boolean same = (with & SHIFT) != 0 && usual == usual(with & ~SHIFT, code);
        if (usual != null && !same && !found.contains(of(with, code))) {
          found.add(of(with, code));
        }
      }
    }
    return found;
  }

  /** How the keys are called, such as "Alt + B". */
  static String name(Context context, String shortcut) {
    int with = with(shortcut);
    int code = code(shortcut);
    String key = null;
    for (int i = 0; i < NAMED.length; i++) {
      if (NAMED[i] == code) {
        key = context.getResources().getStringArray(R.array.key_names)[i];
      }
    }
    if (key == null) {
      String known = KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' ');
      key = known.length() == 1 ? known : known.toLowerCase(Locale.ROOT);
    }
    return ((with & CTRL) != 0 ? "Ctrl + " : "") + ((with & ALT) != 0 ? "Alt + " : "")
        + ((with & SHIFT) != 0 ? "Shift + " : "") + ((with & META) != 0 ? "Windows + " : "") + key;
  }
}
