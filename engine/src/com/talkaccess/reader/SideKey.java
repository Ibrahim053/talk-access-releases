/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

/**
 * Three presses of the side button turn the speech off and on. Android gives this button to nobody,
 * but the screen goes off and on with each press. The user can turn this off in the settings of the
 * gestures.
 */
final class SideKey {

  private static final long BETWEEN_MS = 1800;

  /** More presses call for help on many phones, so a fourth one must not come. */
  private static final long AFTER_MS = 800;

  private static final long REST_MS = 2000;

  private final Context context;
  private final Runnable task;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable end = this::end;
  private int count;
  private long last;
  private long ended;

  SideKey(Context context, Runnable task) {
    this.context = context;
    this.task = task;
  }

  private boolean lastOn = true;
  private long cameraAt = -10_000;
  private long lookUntil;

  /** How often the screen is asked for after the first press. Android tells about it late. */
  private static final long LOOK_MS = 40;

  private static final long LOOK_FOR_MS = 1200;
  private static final long LATE_MS = 500;

  private final Runnable look = this::look;

  private void look() {
    PowerManager power = context.getSystemService(PowerManager.class);
    changed(power.isInteractive());
    if (SystemClock.uptimeMillis() < lookUntil + LATE_MS) {
      main.postDelayed(look, LOOK_MS);
    }
  }

  /**
   * On many phones two fast presses open the camera and leave the screen as it is, so the camera
   * stands for the presses that nobody can see.
   */
  void camera() {
    long now = SystemClock.uptimeMillis();
    if (Settings.get(context).sideKey && now - ended >= REST_MS && now - cameraAt > BETWEEN_MS) {
      cameraAt = now;
      count = now - last <= BETWEEN_MS ? Math.min(2, count + 1) : 2;
      last = now;
      Log.i("TalkAccess", "side button and camera " + count);
      begin();
    }
  }

  /** The third press comes soon. Until then the phone must not fall asleep. */
  @SuppressWarnings("deprecation")
  private void begin() {
    lookUntil = SystemClock.uptimeMillis() + LOOK_FOR_MS;
    context.getSystemService(PowerManager.class)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "talkaccess:side")
        .acquire(LOOK_FOR_MS + 100);
    main.removeCallbacks(look);
    main.postDelayed(look, LOOK_MS);
  }

  /**
   * Android tells that the screen went on or off. This comes late, often after the next press. As
   * long as the screen is asked for its state it would count a press twice, so it does not count.
   */
  void told(boolean on) {
    if (SystemClock.uptimeMillis() >= lookUntil + LATE_MS) {
      changed(on);
    }
  }

  private void changed(boolean on) {
    if (on != lastOn) {
      lastOn = on;
      pressed(on);
    }
  }

  private void pressed(boolean on) {
    long now = SystemClock.uptimeMillis();
    main.removeCallbacks(end);
    if (now - ended < REST_MS || !Settings.get(context).sideKey) {
      count = 0;
      return;
    }
    count = now - last <= BETWEEN_MS ? count + 1 : 1;
    last = now;
    Log.i("TalkAccess", "side button " + count);
    if (count < 3) {
      begin();
    }
    if (count == 3) {
      // With the screen off the phone would fall asleep before the time is over.
      context.getSystemService(PowerManager.class)
          .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "talkaccess:side")
          .acquire(3 * AFTER_MS);
      main.postDelayed(end, AFTER_MS);
    }
  }

  @SuppressWarnings("deprecation")
  private void end() {
    count = 0;
    ended = SystemClock.uptimeMillis();
    Log.i("TalkAccess", "side button three times");
    task.run();
    PowerManager power = context.getSystemService(PowerManager.class);
    if (!power.isInteractive()) {
      // Three presses leave the screen off when it was on before.
      power.newWakeLock(
              PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
              "talkaccess:side")
          .acquire(1000);
    }
  }
}
