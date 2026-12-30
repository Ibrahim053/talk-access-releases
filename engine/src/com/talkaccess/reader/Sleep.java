/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

/**
 * Knows whether the screen is off. When the user locks the phone, Android puts the lock screen with
 * all its notifications in front, although nobody looks at it. The reader must not read it then.
 */
final class Sleep {

  /** The lock screen builds itself again while the phone wakes up. */
  private static final long WAKING_MS = 3000;

  private static final String SYSTEM = "com.android.systemui";

  private final PowerManager power;
  private final KeyguardManager lock;
  private boolean asleep;
  private boolean told;
  private long wokeAt = -WAKING_MS;

  Sleep(AccessibilityService service) {
    power = (PowerManager) service.getSystemService(AccessibilityService.POWER_SERVICE);
    lock = (KeyguardManager) service.getSystemService(AccessibilityService.KEYGUARD_SERVICE);
  }

  /** Asks Android itself, because its message about the screen comes later than the lock screen. */
  synchronized boolean isAsleep() {
    boolean on = power.isInteractive();
    if (on && asleep) {
      wokeAt = SystemClock.uptimeMillis();
      told = false;
    }
    asleep = !on;
    return asleep;
  }

  boolean isLocked() {
    return lock != null && lock.isKeyguardLocked();
  }

  /** The lock screen has come because the phone wakes up, not because the user opened something. */
  boolean isWaking() {
    return !isAsleep() && SystemClock.uptimeMillis() - wokeAt < WAKING_MS && isLocked();
  }

  /** Android tells it here. While the screen is off nothing asks, so it must be noted at once. */
  synchronized void onScreen(boolean on) {
    if (on) {
      isAsleep();
    } else {
      asleep = true;
    }
  }

  /** Returns true once each time the phone wakes up. */
  synchronized boolean tellLock() {
    boolean first = !told;
    told = true;
    return first;
  }

  /** What needs no answer at all while the screen is off. */
  static boolean isQuiet(int type) {
    return type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        || type == AccessibilityEvent.TYPE_VIEW_SCROLLED
        || type == AccessibilityEvent.TYPE_VIEW_FOCUSED
        || type == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED;
  }

  static boolean isSystem(AccessibilityEvent event) {
    return SYSTEM.contentEquals(String.valueOf(event.getPackageName()));
  }

  /** Whether nobody needs to hear about this event now. */
  boolean isUseless(AccessibilityEvent event) {
    switch (event.getEventType()) {
      case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
      case AccessibilityEvent.TYPE_VIEW_FOCUSED:
      case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
        return isAsleep();
      case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
        return isAsleep() || isSystem(event) && isWaking();
      case AccessibilityEvent.TYPE_ANNOUNCEMENT:
        return isSystem(event) && isAsleep();
      default:
        return false;
    }
  }
}
