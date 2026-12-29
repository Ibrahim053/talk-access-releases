/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.content.pm.ActivityInfo;
import android.graphics.PixelFormat;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * Keeps the screen upright, also when the phone is turned. An invisible window of one point asks
 * Android for it, so no permission is needed. Used on the main thread.
 */
final class Upright {

  private final AccessibilityService service;
  private final WindowManager windows;
  private View view;

  Upright(AccessibilityService service) {
    this.service = service;
    windows = (WindowManager) service.getSystemService(AccessibilityService.WINDOW_SERVICE);
  }

  void set(boolean on) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP_MR1 || on == (view != null)) {
      return;
    }
    if (!on) {
      windows.removeViewImmediate(view);
      view = null;
      return;
    }
    View point = new View(service);
    point.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    WindowManager.LayoutParams place =
        new WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSPARENT);
    place.gravity = Gravity.TOP | Gravity.LEFT;
    place.screenOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    try {
      windows.addView(point, place);
      view = point;
    } catch (WindowManager.BadTokenException | IllegalStateException e) {
      Log.i("TalkAccess", "the screen cannot be kept upright: " + e);
    }
  }
}
