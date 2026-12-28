/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;

/** What each gesture does. */
enum Gesture {
  NEXT,
  PREVIOUS,
  ROTOR_NEXT,
  ROTOR_PREVIOUS,
  ROTOR_SETTING,
  FIRST,
  LAST,
  CLICK,
  LONG_CLICK,
  READ,
  TIME,
  MENU,
  CLIPBOARD,
  COPY,
  APPEND,
  SILENT,
  BACK(AccessibilityService.GLOBAL_ACTION_BACK),
  HOME(AccessibilityService.GLOBAL_ACTION_HOME),
  RECENTS(AccessibilityService.GLOBAL_ACTION_RECENTS),
  NOTIFICATIONS(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS),
  QUICK_SETTINGS(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);

  final int global;

  Gesture() {
    this(0);
  }

  Gesture(int global) {
    this.global = global;
  }

  static Gesture of(int gesture, int movement) {
    boolean down = movement == Settings.DOWN_IS_NEXT;
    boolean left = movement == Settings.LEFT_IS_NEXT;
    switch (gesture) {
      case AccessibilityService.GESTURE_SWIPE_RIGHT:
        return down ? ROTOR_NEXT : left ? PREVIOUS : NEXT;
      case AccessibilityService.GESTURE_SWIPE_LEFT:
        return down ? ROTOR_PREVIOUS : left ? NEXT : PREVIOUS;
      case AccessibilityService.GESTURE_SWIPE_DOWN:
        return down ? NEXT : ROTOR_NEXT;
      case AccessibilityService.GESTURE_SWIPE_UP:
        return down ? PREVIOUS : ROTOR_PREVIOUS;
      case AccessibilityService.GESTURE_SWIPE_UP_AND_DOWN:
        return FIRST;
      case AccessibilityService.GESTURE_SWIPE_DOWN_AND_UP:
        return LAST;
      case AccessibilityService.GESTURE_SWIPE_LEFT_AND_RIGHT:
        return RECENTS;
      case AccessibilityService.GESTURE_SWIPE_RIGHT_AND_LEFT:
        return BACK;
      case AccessibilityService.GESTURE_SWIPE_LEFT_AND_UP:
        return NOTIFICATIONS;
      case AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP:
        return READ;
      case AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN:
        return ROTOR_SETTING;
      case AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT:
        return MENU;
      case AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP:
        return TIME;
      case AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD:
        return COPY;
      case AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP_AND_HOLD:
        return APPEND;
      case AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP_AND_HOLD:
        return CLIPBOARD;
      case AccessibilityService.GESTURE_DOUBLE_TAP_AND_HOLD:
      case AccessibilityService.GESTURE_SWIPE_UP_AND_RIGHT:
        return LONG_CLICK;
      case AccessibilityService.GESTURE_DOUBLE_TAP:
      case AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP:
        return CLICK;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_UP:
        return HOME;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN:
        return NOTIFICATIONS;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT:
        return RECENTS;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT:
        return QUICK_SETTINGS;
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT:
        return ROTOR_SETTING;
      case AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP:
        return SILENT;
      default:
        return null;
    }
  }
}
