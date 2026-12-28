/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

/**
 * Makes the screen black for the people around, while the reader goes on. After a restart it is
 * always off. Used on the main thread.
 */
final class Curtain {

  private final AccessibilityService service;
  private final WindowManager windows;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable restore = this::draw;

  /** What the user wants. For a picture of the screen it goes away for a moment. */
  private boolean wanted;

  private View view;

  Curtain(AccessibilityService service) {
    this.service = service;
    windows = (WindowManager) service.getSystemService(AccessibilityService.WINDOW_SERVICE);
  }

  boolean isSupported() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && windows != null;
  }

  boolean isOn() {
    return wanted;
  }

  /** Returns whether it is closed now. */
  boolean toggle() {
    main.removeCallbacks(restore);
    wanted = !wanted;
    draw();
    return view != null;
  }

  /** Takes it away, so that a picture of the screen shows something. */
  void lift() {
    main.removeCallbacks(restore);
    remove();
  }

  void putBack(long delay) {
    main.removeCallbacks(restore);
    main.postDelayed(restore, delay);
  }

  void close() {
    wanted = false;
    lift();
  }

  private void remove() {
    if (view != null) {
      windows.removeViewImmediate(view);
      view = null;
    }
  }

  private void draw() {
    if (!wanted) {
      remove();
      return;
    }
    if (view != null || !isSupported()) {
      return;
    }
    View black = new View(service);
    black.setBackgroundColor(Color.BLACK);
    black.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    WindowManager.LayoutParams place =
        new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Fingers and the keyboard go through it to the app.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.OPAQUE);
    // It also saves the battery. 0 would turn off the screen on some phones.
    place.screenBrightness = 0.01f;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      place.layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
      place.setFitInsetsTypes(0);
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      place.layoutInDisplayCutoutMode =
          WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
    }
    try {
      windows.addView(black, place);
      view = black;
    } catch (WindowManager.BadTokenException | IllegalStateException e) {
      Log.i("TalkAccess", "no curtain: " + e);
      wanted = false;
    }
  }
}
