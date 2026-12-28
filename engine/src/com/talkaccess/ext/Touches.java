/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

/** Touches the screen for a command or an extension. */
final class Touches {

  private final AccessibilityService service;

  Touches(AccessibilityService service) {
    this.service = service;
  }

  boolean tap(float x, float y) {
    return stroke(x, y, x, y, Math.max(50, ViewConfiguration.getTapTimeout() / 2));
  }

  boolean press(float x, float y, long duration) {
    return stroke(x, y, x, y, duration);
  }

  boolean swipe(float x1, float y1, float x2, float y2, long duration) {
    return stroke(x1, y1, x2, y2, duration);
  }

  boolean tap(AccessibilityNodeInfo node) {
    Rect bounds = bounds(node);
    return bounds != null && tap(bounds.exactCenterX(), bounds.exactCenterY());
  }

  boolean press(AccessibilityNodeInfo node, long duration) {
    Rect bounds = bounds(node);
    return bounds != null && press(bounds.exactCenterX(), bounds.exactCenterY(), duration);
  }

  /** Values of 1 or less are parts of the screen width or height. */
  float[] toPixels(double... values) {
    boolean parts = true;
    for (double value : values) {
      parts &= value <= 1;
    }
    DisplayMetrics size = size();
    float[] pixels = new float[values.length];
    for (int i = 0; i < values.length; i++) {
      int full = i % 2 == 0 ? size.widthPixels : size.heightPixels;
      pixels[i] = (float) (parts ? Math.min(values[i] * full, full - 1) : values[i]);
    }
    return pixels;
  }

  DisplayMetrics size() {
    DisplayMetrics metrics = new DisplayMetrics();
    WindowManager windows = (WindowManager) service.getSystemService(AccessibilityService.WINDOW_SERVICE);
    windows.getDefaultDisplay().getRealMetrics(metrics);
    return metrics;
  }

  private static Rect bounds(AccessibilityNodeInfo node) {
    if (node == null) {
      return null;
    }
    Rect bounds = new Rect();
    node.getBoundsInScreen(bounds);
    return bounds.isEmpty() || bounds.centerX() < 0 || bounds.centerY() < 0 ? null : bounds;
  }

  private boolean stroke(float x1, float y1, float x2, float y2, long duration) {
    // Before Android 7 a service cannot touch the screen.
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.N
        || x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) {
      return false;
    }
    Path path = new Path();
    path.moveTo(x1, y1);
    if (x1 != x2 || y1 != y2) {
      path.lineTo(x2, y2);
    }
    long time = Math.max(1, Math.min(duration, GestureDescription.getMaxGestureDuration()));
    GestureDescription gesture =
        new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(path, 0, time))
            .build();
    return service.dispatchGesture(gesture, null, null);
  }
}
