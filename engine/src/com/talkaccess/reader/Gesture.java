/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;

/** What a gesture can do. The names for the user are in the array action_names, in this order. */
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
  QUICK_SETTINGS(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS),
  POWER(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG),
  LOCK(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN),
  SCREENSHOT(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT),
  NEXT_HEADING,
  PREVIOUS_HEADING,
  PAGE_NEXT,
  PAGE_PREVIOUS,
  ITEMS,
  REPEAT,
  SETTINGS,
  ASSISTANT,
  TRANSLATE,
  READ_ALL,
  ROTOR_SETTING_BACK,
  OCR_ITEM,
  OCR_SCREEN,
  CALL_OR_MEDIA,
  CURTAIN,
  BRAILLE,
  PAUSE,
  LABEL,
  PLACE,
  PAGE_RIGHT,
  PAGE_LEFT,
  PASS,
  CUT,
  PASTE,
  COPY_SPOKEN,
  PRACTICE,
  APP_BEFORE,
  APP_AFTER,
  GROUP_IN,
  GROUP_OUT,
  DESCRIBE,
  ASK,
  SURROUNDINGS,
  WRITE,
  UNDO,
  REDO,
  STATUS,
  DICTATE,
  PIECES,
  EXPLORE,
  WATCH,
  MARKS,
  NOTHING;

  private static final boolean NEW = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;

  final int global;

  Gesture() {
    this(0);
  }

  Gesture(int global) {
    this.global = global;
  }

  boolean isSupported() {
    if (this == OCR_ITEM || this == OCR_SCREEN) {
      return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
    }
    if (this == CURTAIN) {
      return Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1;
    }
    if (this == PASS || this == WRITE) {
      return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }
    return this != LOCK && this != SCREENSHOT || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
  }

  /** Null when a later version has written the name. */
  static Gesture named(String name) {
    for (Gesture gesture : values()) {
      if (gesture.name().equals(name)) {
        return gesture;
      }
    }
    return null;
  }

  /** What a gesture does while the user has not changed it. */
  static Gesture of(int gesture, int movement, int layout) {
    Gesture own = layout == Settings.LIKE_IPHONE ? likeIphone(gesture) : null;
    return own == null ? of(gesture, movement) : own;
  }

  /** The gestures that are other ones with VoiceOver. The rest is the same in both. */
  private static Gesture likeIphone(int gesture) {
    switch (gesture) {
      case AccessibilityService.GESTURE_2_FINGER_SINGLE_TAP:
        return PAUSE;
      case AccessibilityService.GESTURE_2_FINGER_TRIPLE_TAP:
        return ITEMS;
      case AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP_AND_HOLD:
        return LABEL;
      case AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP:
        return PLACE;
      case AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP:
        return SILENT;
      case AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP:
        return CURTAIN;
      case AccessibilityService.GESTURE_2_FINGER_SWIPE_RIGHT:
        return GROUP_IN;
      case AccessibilityService.GESTURE_2_FINGER_SWIPE_LEFT:
        return GROUP_OUT;
      case Touches.THREE_FINGERS_FOUR_TAPS:
        return COPY_SPOKEN;
      case Touches.ONE_FINGER_THREE_TAPS:
        return LONG_CLICK;
      case AccessibilityService.GESTURE_3_FINGER_SINGLE_TAP_AND_HOLD:
        return PASTE;
      case AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP_AND_HOLD:
        return CUT;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_UP:
        return PAGE_NEXT;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_DOWN:
        return PAGE_PREVIOUS;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_LEFT:
        return PAGE_RIGHT;
      case AccessibilityService.GESTURE_3_FINGER_SWIPE_RIGHT:
        return PAGE_LEFT;
      case AccessibilityService.GESTURE_4_FINGER_SINGLE_TAP:
        return FIRST;
      case AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP:
        return PRACTICE;
      case AccessibilityService.GESTURE_4_FINGER_TRIPLE_TAP:
        return SURROUNDINGS;
      case AccessibilityService.GESTURE_4_FINGER_DOUBLE_TAP_AND_HOLD:
        return OCR_SCREEN;
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_DOWN:
        return ASSISTANT;
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_UP:
        // Older phones do not know the swipe from the lower edge and the turning fingers.
        return NEW ? NOTHING : HOME;
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT:
        return NEW ? APP_BEFORE : null;
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_LEFT:
        return NEW ? APP_AFTER : null;
      case Touches.FROM_TOP:
        return QUICK_SETTINGS;
      case Touches.FROM_TOP_LONG:
        return NOTIFICATIONS;
      default:
        return null;
    }
  }

  private static Gesture of(int gesture, int movement) {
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
      case AccessibilityService.GESTURE_SWIPE_LEFT_AND_DOWN:
        return PIECES;
      case AccessibilityService.GESTURE_SWIPE_RIGHT_AND_UP:
        return READ;
      case AccessibilityService.GESTURE_SWIPE_RIGHT_AND_DOWN:
        return ROTOR_SETTING;
      case AccessibilityService.GESTURE_SWIPE_DOWN_AND_RIGHT:
        return MENU;
      case AccessibilityService.GESTURE_SWIPE_UP_AND_LEFT:
        return NOTHING;
      case AccessibilityService.GESTURE_SWIPE_DOWN_AND_LEFT:
        return ASSISTANT;
      case Touches.TURN_RIGHT:
        return ROTOR_SETTING;
      case Touches.TURN_LEFT:
      case AccessibilityService.GESTURE_4_FINGER_SWIPE_RIGHT:
        return ROTOR_SETTING_BACK;
      case Touches.SCRUB:
        return BACK;
      case Touches.FROM_BOTTOM:
        return HOME;
      case Touches.FROM_BOTTOM_LONG:
        return RECENTS;
      case Touches.FROM_TOP:
        return NOTIFICATIONS;
      case Touches.FROM_TOP_LONG:
        return QUICK_SETTINGS;
      case Touches.THREE_FINGERS_FOUR_TAPS:
        return CURTAIN;
      case Touches.TWO_FINGERS_FOUR_TAPS:
        return SETTINGS;
      case Touches.FOUR_FINGERS_TAP_TOP:
        return FIRST;
      case Touches.FOUR_FINGERS_TAP_BOTTOM:
        return LAST;
      case AccessibilityService.GESTURE_2_FINGER_SWIPE_UP:
        return READ_ALL;
      case AccessibilityService.GESTURE_2_FINGER_SWIPE_DOWN:
        return READ;
      case AccessibilityService.GESTURE_2_FINGER_DOUBLE_TAP:
        return CALL_OR_MEDIA;
      case AccessibilityService.GESTURE_3_FINGER_DOUBLE_TAP:
        return BRAILLE;
      case AccessibilityService.GESTURE_3_FINGER_TRIPLE_TAP:
        return CURTAIN;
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
