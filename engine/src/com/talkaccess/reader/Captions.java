/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * Shows at the lower edge what the reader says, for somebody who sees or who hears badly. The
 * reader itself does not find it, and the fingers go through it.
 */
final class Captions {

  private final AccessibilityService service;
  private final WindowManager windows;
  private final Handler main = new Handler(Looper.getMainLooper());
  private volatile TextView view;

  Captions(AccessibilityService service) {
    this.service = service;
    windows = (WindowManager) service.getSystemService(AccessibilityService.WINDOW_SERVICE);
  }

  /** Runs on the main thread. */
  void set(boolean on) {
    if (on == (view != null)) {
      return;
    }
    if (!on) {
      windows.removeViewImmediate(view);
      view = null;
      return;
    }
    TextView text = new TextView(service);
    text.setTextSize(20);
    text.setTextColor(Color.WHITE);
    // Not black, because many screens are black.
    text.setBackgroundColor(0xF0263850);
    text.setGravity(Gravity.CENTER);
    text.setMaxLines(4);
    int space = Math.round(8 * service.getResources().getDisplayMetrics().density);
    text.setPadding(space, space, space, space);
    text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    WindowManager.LayoutParams place =
        new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT);
    place.gravity = Gravity.BOTTOM;
    try {
      windows.addView(text, place);
      view = text;
    } catch (WindowManager.BadTokenException | IllegalStateException e) {
      Log.i("TalkAccess", "no captions: " + e);
    }
  }

  /** Can be called from every thread. */
  void show(String text) {
    if (view == null || text.trim().isEmpty()) {
      return;
    }
    main.post(
        () -> {
          TextView shown = view;
          if (shown != null) {
            shown.setText(text);
            if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
              shown.post(
                  () ->
                      Log.i(
                          "TalkAccess",
                          "captions " + shown.getHeight() + " " + shown.getLineCount()));
            }
          }
        });
  }
}
