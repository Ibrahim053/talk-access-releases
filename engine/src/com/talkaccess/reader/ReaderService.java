/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityGestureEvent;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Date;

/** The part that Android talks to. It only passes the work on, so it is always free. */
public final class ReaderService extends AccessibilityService {

  private static final long STUCK_MS = 1500;
  private static final long UPDATE_FIRST_MS = 60_000;
  private static final long UPDATE_EVERY_MS = 24L * 60 * 60 * 1000;

  static volatile boolean running;

  private final Handler main = new Handler(Looper.getMainLooper());
  private Speaker speaker;
  private Engine engine;
  private Menu menu;
  private Settings settings;

  private final BroadcastReceiver unlocked =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          if (speaker != null) {
            speaker.connect();
          }
        }
      };

  /** Says the time when the screen goes on, like other readers do. */
  private final BroadcastReceiver screen =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          if (speaker == null) {
            return;
          }
          if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
            speaker.say(DateFormat.getTimeFormat(context).format(new Date()), false);
          } else {
            speaker.say(getString(R.string.screen_off), true);
          }
        }
      };

  private final Runnable lookForUpdate = this::lookForUpdate;

  private void lookForUpdate() {
    main.removeCallbacks(lookForUpdate);
    main.postDelayed(lookForUpdate, UPDATE_EVERY_MS);
    Updater updater = Updater.get(this);
    if (settings.autoUpdate) {
      updater.checkQuietly(
          () -> {
            if (speaker != null) {
              speaker.say(getString(R.string.update_new, updater.build()), false);
            }
          });
    }
  }

  @Override
  protected void onServiceConnected() {
    Errors.watch(this);
    stopParts();
    settings = Settings.get(this);
    speaker = new Speaker(this);
    engine = new Engine(this, speaker);
    menu = new Menu(this, speaker, engine);
    AccessibilityServiceInfo info = getServiceInfo();
    if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES;
      setServiceInfo(info);
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
    }
    if (!running) {
      IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
      filter.addAction(Intent.ACTION_SCREEN_OFF);
      registerReceiver(screen, filter);
    }
    running = true;
    main.removeCallbacks(lookForUpdate);
    main.postDelayed(lookForUpdate, UPDATE_FIRST_MS);
    speaker.say(getString(R.string.welcome), true);
  }

  @Override
  public boolean onUnbind(Intent intent) {
    if (speaker != null) {
      speaker.say(getString(R.string.bye), true);
    }
    // Leaves the voice a moment to say it.
    menu.close();
    main.removeCallbacks(lookForUpdate);
    Speaker old = speaker;
    speaker = null;
    if (engine != null) {
      engine.close();
      engine = null;
    }
    main.postDelayed(
        () -> {
          if (old != null) {
            old.close();
          }
        },
        1500);
    running = false;
    try {
      unregisterReceiver(screen);
      unregisterReceiver(unlocked);
    } catch (IllegalArgumentException e) {
      Log.i("TalkAccess", "no receiver");
    }
    return false;
  }

  private void stopParts() {
    if (menu != null) {
      menu.close();
    }
    if (engine != null) {
      engine.close();
    }
    if (speaker != null) {
      speaker.close();
    }
  }

  @Override
  public void onAccessibilityEvent(AccessibilityEvent event) {
    if (engine != null) {
      engine.onEvent(event);
    }
  }

  @Override
  public void onInterrupt() {
    if (speaker != null) {
      speaker.stop();
    }
  }

  @Override
  public boolean onGesture(AccessibilityGestureEvent event) {
    return onGestureId(event.getGestureId());
  }

  @Override
  @SuppressWarnings("deprecation")
  protected boolean onGesture(int gesture) {
    return onGestureId(gesture);
  }

  private boolean onGestureId(int gesture) {
    if (engine == null) {
      return false;
    }
    Gesture action = Gesture.of(gesture, settings.movement);
    Log.i("TalkAccessGesture", String.valueOf(action));
    if (action == null) {
      return false;
    }
    if (action.global == 0) {
      Stopwatch.gesture();
    }
    Engine used = engine;
    switch (action) {
      case NEXT:
        used.onGesture(() -> used.move(true));
        break;
      case PREVIOUS:
        used.onGesture(() -> used.move(false));
        break;
      case ROTOR_NEXT:
        used.onGesture(() -> used.rotor(true));
        break;
      case ROTOR_PREVIOUS:
        used.onGesture(() -> used.rotor(false));
        break;
      case ROTOR_SETTING:
        used.onGesture(() -> used.chooseRotor(1));
        break;
      case FIRST:
        used.onGesture(() -> used.first(true));
        break;
      case LAST:
        used.onGesture(() -> used.first(false));
        break;
      case CLICK:
        used.onGesture(() -> used.click(false));
        break;
      case LONG_CLICK:
        used.onGesture(() -> used.click(true));
        break;
      case READ:
        used.onGesture(used::readFromHere);
        break;
      case COPY:
        used.onGesture(() -> used.copy(false));
        break;
      case APPEND:
        used.onGesture(() -> used.copy(true));
        break;
      case MENU:
      case CLIPBOARD:
        Menu shown = menu;
        String spoken = speaker.last();
        used.onGesture(
            () -> {
              AccessibilityNodeInfo editor = used.editor();
              main.post(
                  () -> {
                    if (action == Gesture.MENU) {
                      shown.open(editor, spoken);
                    } else {
                      shown.openClips(editor);
                    }
                  });
            });
        break;
      case TIME:
        speaker.say(time(), true);
        return true;
      case SILENT:
        boolean on = speaker.toggleSilent();
        speaker.stop();
        speaker.sayAlways(getString(on ? R.string.resumed : R.string.paused));
        return true;
      default:
        // Android does these itself, also while an app hangs.
        performGlobalAction(action.global);
        return true;
    }
    main.postDelayed(
        () -> {
          if (used == engine && used.isStuck()) {
            speaker.say(getString(R.string.frozen), true);
          }
        },
        STUCK_MS);
    return true;
  }

  String time() {
    BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
    int level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    String time = DateFormat.getTimeFormat(this).format(new Date());
    return getString(R.string.time, time, level);
  }
}
