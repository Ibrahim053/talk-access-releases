/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.view.InputDevice;
import android.view.KeyEvent;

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

  /** What the key does together with Alt, or null when the app gets it. */
  static Gesture find(KeyEvent event) {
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
