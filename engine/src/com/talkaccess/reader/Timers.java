/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.util.Calendar;

/**
 * Turns the speech off after a time, tells when a time is over, and says the time each hour. The
 * phone may sleep meanwhile, so Android's alarms are used. Everything runs on the main thread.
 */
final class Timers {

  interface Listener {
    void onSleep();

    void onOver(int minutes);

    void onHour();
  }

  static final int NEVER = 0;
  static final int HOUR = 1;
  static final int HALF_HOUR = 2;
  static final int HOUR_ALWAYS = 3;
  static final int HALF_HOUR_ALWAYS = 4;

  private static final long MINUTE_MS = 60_000;

  private final Context context;
  private final Settings settings;
  private final Listener listener;
  private final Alarm sleep;
  private final Alarm over;
  private final Alarm clock;
  private int minutes;

  Timers(Context context, Listener listener) {
    this.context = context;
    this.listener = listener;
    settings = Settings.get(context);
    sleep = new Alarm("sleep", listener::onSleep);
    over = new Alarm("over", () -> listener.onOver(minutes));
    clock = new Alarm("clock", this::onClock);
    planClock();
  }

  void sleepAfter(int minutes) {
    sleep.set(minutes * MINUTE_MS);
  }

  void tellAfter(int minutes) {
    this.minutes = minutes;
    over.set(minutes * MINUTE_MS);
  }

  boolean isRunning() {
    return sleep.end != 0 || over.end != 0;
  }

  /** The minutes until the next one is over, at least 1. */
  int left() {
    long end = sleep.end == 0 || over.end != 0 && over.end < sleep.end ? over.end : sleep.end;
    return (int) Math.max(1, (end - SystemClock.elapsedRealtime() + MINUTE_MS - 1) / MINUTE_MS);
  }

  void stop() {
    sleep.cancel();
    over.cancel();
  }

  void close() {
    stop();
    clock.cancel();
  }

  /** Also called when the user has changed what he wants, or the clock of the phone. */
  void planClock() {
    clock.cancel();
    if (settings.sayTime != NEVER) {
      clock.set(untilNext(Calendar.getInstance(), isHalf()));
    }
  }

  private boolean isHalf() {
    return settings.sayTime == HALF_HOUR || settings.sayTime == HALF_HOUR_ALWAYS;
  }

  static long untilNext(Calendar now, boolean half) {
    long part = half ? 30 * MINUTE_MS : 60 * MINUTE_MS;
    long past = now.get(Calendar.MINUTE) * MINUTE_MS + now.get(Calendar.SECOND) * 1000L
        + now.get(Calendar.MILLISECOND);
    return part - past % part;
  }

  private void onClock() {
    PowerManager power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
    boolean always =
        settings.sayTime == HOUR_ALWAYS || settings.sayTime == HALF_HOUR_ALWAYS;
    // A sleeping phone can bring the alarm late, and then the time is not a full hour any more.
    long next = untilNext(Calendar.getInstance(), isHalf());
    long part = isHalf() ? 30 * MINUTE_MS : 60 * MINUTE_MS;
    boolean late = part - next > 2 * MINUTE_MS && next > MINUTE_MS;
    if (!late && (always || power != null && power.isInteractive())) {
      listener.onHour();
    }
    // It can come a moment too early, and must not come twice.
    clock.set(next < MINUTE_MS ? next + part : next);
  }

  private final class Alarm {
    private final String name;
    private final Runnable task;
    private final AlarmManager alarms =
        (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);

    /** For Android 7 and later. */
    private Object ringer;

    private BroadcastReceiver receiver;
    private PendingIntent intent;
    private long end;

    Alarm(String name, Runnable task) {
      this.name = name;
      this.task = task;
    }

    void set(long delay) {
      cancel();
      end = SystemClock.elapsedRealtime() + delay;
      int type = AlarmManager.ELAPSED_REALTIME_WAKEUP;
      Handler main = new Handler(Looper.getMainLooper());
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        AlarmManager.OnAlarmListener created = this::ring;
        ringer = created;
        try {
          alarms.setExact(type, end, name, created, main);
        } catch (SecurityException e) {
          // Without the permission it can come some minutes late.
          alarms.set(type, end, name, created, main);
        }
        return;
      }
      String action = context.getPackageName() + ".TIMER_" + name;
      receiver =
          new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
              ring();
            }
          };
      context.registerReceiver(receiver, new IntentFilter(action));
      intent =
          PendingIntent.getBroadcast(
              context,
              0,
              new Intent(action).setPackage(context.getPackageName()),
              PendingIntent.FLAG_UPDATE_CURRENT);
      alarms.setExact(type, end, intent);
    }

    private void ring() {
      if (end != 0) {
        cancel();
        task.run();
      }
    }

    void cancel() {
      end = 0;
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && ringer != null) {
        alarms.cancel((AlarmManager.OnAlarmListener) ringer);
        ringer = null;
      }
      if (receiver != null) {
        context.unregisterReceiver(receiver);
        alarms.cancel(intent);
        receiver = null;
      }
    }
  }
}
