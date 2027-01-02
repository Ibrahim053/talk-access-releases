/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.view.InputDevice;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.List;

/** The keys of a keyboard that is connected to the phone. Alt with another key is for the reader. */
final class Keys {

  private Keys() {}

  /** Whether a keyboard with letters is there. The buttons on the side of the phone are none. */
  static boolean isConnected() {
    for (int id : InputDevice.getDeviceIds()) {
      InputDevice device = InputDevice.getDevice(id);
      if (device != null && !device.isVirtual()
          && device.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) {
        return true;
      }
    }
    return false;
  }

  /** Letters alone move on a page, like with VoiceOver. Null while it is off. */
  private static boolean quick;

  private static long homeAt;

  /** The arrows that are down now, and the ones that the app does not get. */
  private static final List<Integer> held = new ArrayList<>();

  private static final List<Integer> taken = new ArrayList<>();
  private static boolean together;
  private static long heldAt;

  /** After the key for the status bar, Alt with an arrow opens what lies behind it. */
  private static boolean inStatus;

  static boolean isArrow(int code) {
    return code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT;
  }

  /** What two arrows together do: like VoiceOver, left and right turn the quick keys on or off. */
  interface Pair {
    void turnQuick();

    void perform(Gesture gesture);

    /** Waits a moment, because a second arrow can follow. Null takes back what waits. */
    void later(Gesture gesture);
  }

  /** Returns whether the reader keeps the arrow for itself. */
  static boolean arrow(KeyEvent event, boolean writing, Pair pair) {
    int code = event.getKeyCode();
    if (event.getAction() == KeyEvent.ACTION_UP) {
      held.remove((Integer) code);
      together = together && !held.isEmpty();
      return taken.remove((Integer) code);
    }
    if (event.getEventTime() - heldAt > 3000 && event.getRepeatCount() == 0) {
      // A key that was lifted unseen.
      held.clear();
      taken.clear();
      together = false;
    }
    heldAt = event.getEventTime();
    boolean used = quick && !writing;
    if (event.getRepeatCount() > 0) {
      if (used && !together) {
        pair.perform(quick(event));
      }
      return taken.contains(code);
    }
    held.add(code);
    if (held.size() == 2) {
      boolean up = held.contains(KeyEvent.KEYCODE_DPAD_UP);
      boolean left = held.contains(KeyEvent.KEYCODE_DPAD_LEFT);
      boolean right = held.contains(KeyEvent.KEYCODE_DPAD_RIGHT);
      if (left && right || used && up) {
        together = true;
        taken.add(code);
        pair.later(null);
        if (left && right) {
          pair.turnQuick();
        } else {
          pair.perform(
              left ? Gesture.ROTOR_SETTING_BACK : right ? Gesture.ROTOR_SETTING : Gesture.CLICK);
        }
        return true;
      }
    }
    if (used && !together) {
      taken.add(code);
      pair.later(quick(event));
      return true;
    }
    return false;
  }

  static boolean toggleQuick() {
    quick = !quick;
    return quick;
  }

  static boolean isInStatus() {
    return inStatus;
  }

  static boolean isQuick() {
    return quick;
  }

  /** To which kind of item a letter alone goes, or null. */
  static Rotor.Setting kind(KeyEvent event) {
    if (!quick || event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed()) {
      return null;
    }
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_H:
        return Rotor.Setting.HEADINGS;
      case KeyEvent.KEYCODE_L:
        return Rotor.Setting.LINKS;
      case KeyEvent.KEYCODE_R:
        return Rotor.Setting.FIELDS;
      case KeyEvent.KEYCODE_B:
        return Rotor.Setting.BUTTONS;
      case KeyEvent.KEYCODE_C:
        return Rotor.Setting.CONTROLS;
      case KeyEvent.KEYCODE_I:
        return Rotor.Setting.IMAGES;
      case KeyEvent.KEYCODE_T:
        return Rotor.Setting.TABLES;
      case KeyEvent.KEYCODE_S:
        return Rotor.Setting.TEXTS;
      case KeyEvent.KEYCODE_W:
        return Rotor.Setting.LANDMARKS;
      case KeyEvent.KEYCODE_X:
        return Rotor.Setting.LISTS;
      case KeyEvent.KEYCODE_M:
        return Rotor.Setting.SAME;
      case KeyEvent.KEYCODE_1:
        return Rotor.Setting.HEADING_1;
      case KeyEvent.KEYCODE_2:
        return Rotor.Setting.HEADING_2;
      case KeyEvent.KEYCODE_3:
        return Rotor.Setting.HEADING_3;
      case KeyEvent.KEYCODE_4:
        return Rotor.Setting.HEADING_4;
      case KeyEvent.KEYCODE_5:
        return Rotor.Setting.HEADING_5;
      case KeyEvent.KEYCODE_6:
        return Rotor.Setting.HEADING_6;
      default:
        return null;
    }
  }

  /** The arrows alone, while the quick keys are on. */
  private static Gesture quick(KeyEvent event) {
    boolean ctrl = event.isCtrlPressed();
    boolean alt = event.isAltPressed();
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        return ctrl ? null : alt ? Gesture.PAGE_RIGHT : Gesture.NEXT;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        return ctrl ? null : alt ? Gesture.PAGE_LEFT : Gesture.PREVIOUS;
      case KeyEvent.KEYCODE_DPAD_UP:
        return ctrl ? Gesture.FIRST : alt ? Gesture.PAGE_PREVIOUS : Gesture.ROTOR_PREVIOUS;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        return ctrl ? Gesture.LAST : alt ? Gesture.PAGE_NEXT : Gesture.ROTOR_NEXT;
      case KeyEvent.KEYCODE_SPACE:
        return ctrl || alt ? null : Gesture.CLICK;
      default:
        return null;
    }
  }

  /** The keys of VoiceOver: Ctrl and Alt together with another key. */
  private static Gesture likeIphone(KeyEvent event) {
    boolean shift = event.isShiftPressed();
    boolean wide = shift || event.isMetaPressed();
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        return wide ? Gesture.ROTOR_SETTING : Gesture.NEXT;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        return wide ? Gesture.ROTOR_SETTING_BACK : Gesture.PREVIOUS;
      case KeyEvent.KEYCODE_DPAD_UP:
        return Gesture.ROTOR_PREVIOUS;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        return Gesture.ROTOR_NEXT;
      case KeyEvent.KEYCODE_SPACE:
        return Gesture.CLICK;
      case KeyEvent.KEYCODE_M:
        return shift ? Gesture.LONG_CLICK : Gesture.STATUS;
      case KeyEvent.KEYCODE_A:
        return Gesture.READ;
      case KeyEvent.KEYCODE_B:
        return Gesture.READ_ALL;
      case KeyEvent.KEYCODE_C:
        return shift ? Gesture.COPY_SPOKEN : Gesture.COPY;
      case KeyEvent.KEYCODE_F:
      case KeyEvent.KEYCODE_I:
        return Gesture.ITEMS;
      case KeyEvent.KEYCODE_S:
        return Gesture.SILENT;
      case KeyEvent.KEYCODE_H:
        boolean twice = event.getEventTime() - homeAt < 600;
        homeAt = event.getAction() == KeyEvent.ACTION_DOWN ? event.getEventTime() : homeAt;
        return twice ? Gesture.RECENTS : Gesture.HOME;
      case KeyEvent.KEYCODE_K:
        return Gesture.PRACTICE;
      case KeyEvent.KEYCODE_N:
        return Gesture.NOTIFICATIONS;
      case KeyEvent.KEYCODE_P:
        return Gesture.PIECES;
      case KeyEvent.KEYCODE_SLASH:
        return Gesture.LABEL;
      case KeyEvent.KEYCODE_MINUS:
        return wide || event.isFunctionPressed() ? Gesture.CURTAIN : Gesture.CALL_OR_MEDIA;
      case KeyEvent.KEYCODE_ESCAPE:
        return Gesture.BACK;
      default:
        return null;
    }
  }

  /** The same for the list of all keys, whatever is turned on at the moment. */
  static Gesture usual(KeyEvent event) {
    boolean wasQuick = quick;
    boolean wasInStatus = inStatus;
    quick = false;
    inStatus = false;
    Gesture found = find(event);
    quick = wasQuick;
    inStatus = wasInStatus;
    return found;
  }

  /** What the key does together with Alt, or null when the app gets it. */
  static Gesture find(KeyEvent event) {
    if (event.isAltPressed() && event.isCtrlPressed()) {
      Gesture like = likeIphone(event);
      inStatus = like == null ? inStatus
          : like == Gesture.STATUS
              || inStatus && (like == Gesture.NEXT || like == Gesture.PREVIOUS);
      return like;
    }
    if (inStatus && event.isAltPressed()) {
      if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) {
        return Gesture.NOTIFICATIONS;
      }
      if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
        return Gesture.QUICK_SETTINGS;
      }
    }
    if (quick && !event.isMetaPressed()) {
      Gesture fast = quick(event);
      if (fast != null) {
        return fast;
      }
    }
    if (!event.isAltPressed() || event.isCtrlPressed() || event.isMetaPressed()) {
      return null;
    }
    boolean shift = event.isShiftPressed();
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_DPAD_RIGHT:
        return shift ? Gesture.LAST : Gesture.NEXT;
      case KeyEvent.KEYCODE_DPAD_LEFT:
        return shift ? Gesture.FIRST : Gesture.PREVIOUS;
      case KeyEvent.KEYCODE_DPAD_DOWN:
        return shift ? Gesture.ROTOR_SETTING : Gesture.ROTOR_NEXT;
      case KeyEvent.KEYCODE_DPAD_UP:
        return shift ? Gesture.ROTOR_SETTING_BACK : Gesture.ROTOR_PREVIOUS;
      case KeyEvent.KEYCODE_ENTER:
      case KeyEvent.KEYCODE_NUMPAD_ENTER:
        return shift ? Gesture.LONG_CLICK : Gesture.CLICK;
      case KeyEvent.KEYCODE_PAGE_DOWN:
        return Gesture.PAGE_NEXT;
      case KeyEvent.KEYCODE_PAGE_UP:
        return Gesture.PAGE_PREVIOUS;
      case KeyEvent.KEYCODE_DEL:
        return Gesture.BACK;
      case KeyEvent.KEYCODE_SPACE:
        return Gesture.MENU;
      case KeyEvent.KEYCODE_A:
        return shift ? Gesture.READ_ALL : Gesture.READ;
      case KeyEvent.KEYCODE_B:
        return Gesture.TIME;
      case KeyEvent.KEYCODE_C:
        return shift ? Gesture.APPEND : Gesture.COPY;
      case KeyEvent.KEYCODE_F:
        return Gesture.ITEMS;
      case KeyEvent.KEYCODE_H:
        return shift ? Gesture.PREVIOUS_HEADING : Gesture.NEXT_HEADING;
      case KeyEvent.KEYCODE_L:
        return Gesture.REPEAT;
      case KeyEvent.KEYCODE_M:
        return Gesture.HOME;
      case KeyEvent.KEYCODE_N:
        return Gesture.NOTIFICATIONS;
      case KeyEvent.KEYCODE_Q:
        return Gesture.SILENT;
      case KeyEvent.KEYCODE_R:
        return Gesture.RECENTS;
      case KeyEvent.KEYCODE_V:
        return Gesture.CLIPBOARD;
      default:
        return null;
    }
  }
}
