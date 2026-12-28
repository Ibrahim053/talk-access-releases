/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext.ui;

import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

/** Moves the screen reader after a screen was built again, so that the user keeps the place. */
public final class ScreenFocus {

  /** Time for a dialog over the screen to close. */
  private static final long WAIT_MS = 400;

  private ScreenFocus() {}

  /** Goes to the item with this text, or to the first item when there is none. */
  public static void moveTo(ViewGroup items, String text) {
    View found = items.getChildAt(0);
    for (int i = 0; i < items.getChildCount(); i++) {
      View item = items.getChildAt(i);
      if (text != null
          && item instanceof TextView
          && TextUtils.equals(((TextView) item).getText(), text)) {
        found = item;
        break;
      }
    }
    View target = found;
    if (target != null) {
      target.postDelayed(
          () ->
              target.performAccessibilityAction(
                  AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null),
          WAIT_MS);
    }
  }
}
