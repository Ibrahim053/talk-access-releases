/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityGestureEvent;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Path;
import android.hardware.camera2.CameraManager;
import android.Manifest;
import android.content.pm.PackageManager;
import android.telecom.TelecomManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.graphics.Region;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** The part that Android talks to. It only passes the work on, so it is always free. */
public final class ReaderService extends AccessibilityService {

  private static final long STUCK_MS = 1500;

  /** The part of the width that belongs to each edge. */
  private static final float EDGE = 0.07f;

  private static final long UPDATE_FIRST_MS = 60_000;
  private static final long UPDATE_EVERY_MS = 60L * 60 * 1000;

  static volatile boolean running;

  private final Handler main = new Handler(Looper.getMainLooper());
  private Speaker speaker;
  private SecondVoice second;
  private Engine engine;
  private Menu menu;
  private TextReader textReader;
  private Watcher watcher;
  private Bookmarks marks;

  /** Where the reader was when the menu opened. */
  private volatile AccessibilityNodeInfo opened;

  /**
   * Goes back to the item from before the menu. Some Androids put the frame around the whole list
   * instead, or nowhere. The task comes afterwards, and may be null.
   */
  void backToItem(Runnable then) {
    Engine used = engine;
    if (used == null) {
      return;
    }
    used.post(
        () -> {
          AccessibilityNodeInfo known = opened;
          AccessibilityNodeInfo here = used.here();
          AccessibilityNodeInfo root = used.root();
          if (known != null && root != null && known.getWindowId() == root.getWindowId()
              && (here == null || Nodes.name(here).isEmpty() || here.isScrollable())
              && known.refresh() && Nodes.isVisible(known)) {
            Log.i("TalkAccessWindow", "back to the item from before the menu");
            used.showAgain(known);
          }
          if (then != null) {
            main.post(then);
          }
        });
  }

  /** Grows with each thing that the user does. */
  volatile int gestureCount;
  private Curtain curtain;
  private Upright upright;
  private Captions captions;
  private final SideKey sideKey = new SideKey(this, this::turnRest);
  private int frameWidth;
  private boolean bigFrame;
  private Apps apps;
  private String spoken = "";
  private Timers timers;
  private Writing writing;

  private static final long TAP_ANSWER_MS = 220;

  /** A Fingers, or null before Android 13 and while Android itself looks at the fingers. */
  private Object fingers;

  /** The braille keyboard has the fingers now. */
  private boolean left;

  private VoiceTest voiceTest;
  private Motion motion;
  private Assistant assistant;
  private Settings settings;
  private Schemes schemes;

  private final BroadcastReceiver unlocked =
      new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
          if (speaker != null) {
            speaker.connect();
            main.postDelayed(lookForVoice, VOICE_TEST_MS);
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
          String action = String.valueOf(intent.getAction());
          if (resting) {
            if (action.equals(Intent.ACTION_SCREEN_ON) || action.equals(Intent.ACTION_SCREEN_OFF)) {
              sideKey.told(action.equals(Intent.ACTION_SCREEN_ON));
            }
            return;
          }
          if (action.equals(Intent.ACTION_TIME_CHANGED)
              || action.equals(Intent.ACTION_TIMEZONE_CHANGED)) {
            timers.planClock();
          } else if (action.equals(Intent.ACTION_USER_PRESENT)) {
            playUnlock();
            lookForUpdate();
          } else if (action.equals(Intent.ACTION_SCREEN_ON)) {
            motion.start();
            KeyguardManager lock = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            boolean locked = lock != null && lock.isKeyguardLocked();
            // Without a lock the phone is open at once.
            if (locked) {
              speaker.play(Sounds.WAKE);
            } else {
              playUnlock();
            }
            lookForUpdate();
            second.say(
                SecondVoice.FOR_STATUS,
                DateFormat.getTimeFormat(context).format(new Date()),
                false);
            if (engine != null) {
              engine.onScreen(true);
            }
            sideKey.told(true);
          } else if (action.equals(Intent.ACTION_POWER_CONNECTED)) {
            sayStatus(R.string.power_on);
          } else if (action.equals(Intent.ACTION_POWER_DISCONNECTED)) {
            sayStatus(R.string.power_off);
          } else if (action.equals(Intent.ACTION_BATTERY_LOW)) {
            sayStatus(R.string.power_low);
          } else {
            sideKey.told(false);
            motion.end();
            if (engine != null) {
              engine.onScreen(false);
            }
            writing.end();
            speaker.stop();
            speaker.play(Sounds.LOCK);
            // The sound comes first, so that it is heard.
            Speaker used = speaker;
            main.postDelayed(() -> used.say(getString(R.string.screen_off), true), 260);
          }
        }
      };

  private long unlockedAt = -10_000;

  private void playUnlock() {
    long now = SystemClock.uptimeMillis();
    if (now - unlockedAt > 1500) {
      speaker.play(Sounds.UNLOCK);
    }
    unlockedAt = now;
  }

  private final InputManager.InputDeviceListener keyboards =
      new InputManager.InputDeviceListener() {
        @Override
        public void onInputDeviceAdded(int id) {
          askForKeys();
        }

        @Override
        public void onInputDeviceRemoved(int id) {
          askForKeys();
        }

        @Override
        public void onInputDeviceChanged(int id) {}
      };

  private final SharedPreferences.OnSharedPreferenceChangeListener choices =
      (stored, key) -> main.post(this::useChoices);

  private int usedTime;

  /** The user has changed a setting that is not only read when it is needed. */
  private void useChoices() {
    if (timers == null || speaker == null) {
      return;
    }
    settings.reload();
    if (resting) {
      return;
    }
    useOwnTouch(settings.ownTouch && !left);
    keepUpright();
    captions.set(settings.captions);
    speaker.usePack();
    drawFrame();
    if (usedTime != settings.sayTime) {
      usedTime = settings.sayTime;
      timers.planClock();
    }
    PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
    if (power.isInteractive()) {
      motion.start();
    }
  }

  private final Runnable lookForUpdate = this::lookForUpdate;

  /** Nobody who does not see knows that the light of the camera is on. */
  private final CameraManager.TorchCallback torch =
      new CameraManager.TorchCallback() {
        private boolean lit;

        @Override
        public void onTorchModeChanged(String camera, boolean on) {
          if (on != lit && speaker != null && settings.status) {
            speaker.say(getString(on ? R.string.light_on : R.string.light_off), false);
          }
          lit = on;
        }
      };

  private void sayStatus(int text) {
    if (settings.status) {
      BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
      int level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
      second.say(SecondVoice.FOR_STATUS, getString(text, level), false);
    }
  }

  private int orientation;

  @Override
  public void onConfigurationChanged(Configuration now) {
    super.onConfigurationChanged(now);
    if (speaker != null && settings.status && orientation != 0 && orientation != now.orientation) {
      boolean wide = now.orientation == Configuration.ORIENTATION_LANDSCAPE;
      speaker.say(getString(wide ? R.string.screen_wide : R.string.screen_high), false);
    }
    orientation = now.orientation;
    if (settings != null) {
      // The language of the phone can be another one now.
      settings.reload();
    }
  }

  private void lookForUpdate() {
    main.removeCallbacks(lookForUpdate);
    main.postDelayed(lookForUpdate, UPDATE_EVERY_MS);
    Updater updater = Updater.get(this);
    // Asked often, but it goes to the network only some times a day.
    boolean saves = getSystemService(PowerManager.class).isPowerSaveMode();
    if (settings.autoUpdate && !saves && updater.isDue()) {
      updater.checkQuietly(
          () -> {
            if (speaker != null) {
              speaker.play(Sounds.ALERT);
              speaker.say(getString(R.string.update_new, updater.name()), false);
            }
          });
    }
  }

  @Override
  protected void onServiceConnected() {
    Errors.watch(this);
    stopParts();
    settings = Settings.get(this);
    schemes = Schemes.get(this);
    speaker = new Speaker(this);
    second = new SecondVoice(this, speaker);
    engine = new Engine(this, speaker, second);
    editKeys = new EditKeys(this, engine, speaker);
    Labels.load(this);
    curtain = new Curtain(this);
    upright = new Upright(this);
    captions = new Captions(this);
    speaker.captions = captions;
    apps = new Apps(this);
    textReader = new TextReader(this, curtain);
    menu = new Menu(this, speaker, engine, textReader);
    watcher = new Watcher(this, speaker, engine);
    marks = new Bookmarks(this, speaker, engine);
    assistant = new Assistant(this, speaker, second, engine);
    AccessibilityServiceInfo info = getServiceInfo();
    if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      // Android's own double tap can press twice when a window closes under it.
      info.flags |=
          AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES
              | AccessibilityServiceInfo.FLAG_SERVICE_HANDLES_DOUBLE_TAP;
      setServiceInfo(info);
    }
    timers = new Timers(this, new TimerSpeech());
    usedTime = settings.sayTime;
    motion = new Motion(this, this::hush, () -> menu.askUndo());
    writing = new Writing(this, speaker, engine, apps);
    CameraManager cameras = (CameraManager) getSystemService(CAMERA_SERVICE);
    cameras.unregisterTorchCallback(torch);
    cameras.registerTorchCallback(torch, main);
    useChoices();
    settings.stored.registerOnSharedPreferenceChangeListener(choices);
    InputManager input = (InputManager) getSystemService(INPUT_SERVICE);
    input.unregisterInputDeviceListener(keyboards);
    input.registerInputDeviceListener(keyboards, main);
    askForKeys();
    orientation = getResources().getConfiguration().orientation;
    useOwnTouch(settings.ownTouch);
    main.removeCallbacks(lookForVoice);
    main.postDelayed(lookForVoice, VOICE_TEST_MS);
    schemes.listen(this::askForTouches);
    askForTouches();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_UNLOCKED));
    }
    if (!running) {
      IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
      filter.addAction(Intent.ACTION_SCREEN_OFF);
      filter.addAction(Intent.ACTION_USER_PRESENT);
      filter.addAction(Intent.ACTION_POWER_CONNECTED);
      filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
      filter.addAction(Intent.ACTION_BATTERY_LOW);
      filter.addAction(Intent.ACTION_TIME_CHANGED);
      filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
      registerReceiver(screen, filter);
    }
    running = true;
    resting = false;
    current = this;
    main.removeCallbacks(lookForUpdate);
    main.postDelayed(lookForUpdate, UPDATE_FIRST_MS);
    speaker.play(Sounds.WAKE);
    speaker.say(getString(R.string.welcome), true);
    String news = NewsActivity.afterUpdate(this);
    if (news != null) {
      speaker.say(news, false);
    }
  }

  @Override
  public boolean onUnbind(Intent intent) {
    if (speaker != null) {
      speaker.say(getString(R.string.bye), true);
    }
    if (second != null) {
      second.close();
    }
    timers.close();
    motion.end();
    ((CameraManager) getSystemService(CAMERA_SERVICE)).unregisterTorchCallback(torch);
    useOwnTouch(false);
    main.removeCallbacks(lookForVoice);
    if (voiceTest != null) {
      voiceTest.cancel();
      voiceTest = null;
    }
    settings.stored.unregisterOnSharedPreferenceChangeListener(choices);
    ((InputManager) getSystemService(INPUT_SERVICE)).unregisterInputDeviceListener(keyboards);
    // Leaves the voice a moment to say it.
    menu.close();
    curtain.close();
    upright.set(false);
    captions.set(false);
    assistant.close();
    textReader.close();
    watcher.close();
    marks.close();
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
    current = null;
    try {
      unregisterReceiver(screen);
      unregisterReceiver(unlocked);
    } catch (IllegalArgumentException e) {
      Log.i("TalkAccess", "no receiver");
    }
    return false;
  }

  /** Android tells where a swipe began only when somebody asks. Most users do not need it. */
  private synchronized void askForTouches() {
    AccessibilityServiceInfo info =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? getServiceInfo() : null;
    if (info == null) {
      return;
    }
    int flags =
        schemes.usesEdges()
            ? info.flags | AccessibilityServiceInfo.FLAG_SEND_MOTION_EVENTS
            : info.flags & ~AccessibilityServiceInfo.FLAG_SEND_MOTION_EVENTS;
    if (flags != info.flags) {
      info.flags = flags;
      setServiceInfo(info);
    }
  }

  /** With a keyboard, its keys go through the reader. Without one, nothing is slowed down. */
  private synchronized void askForKeys() {
    AccessibilityServiceInfo info = getServiceInfo();
    if (info == null) {
      return;
    }
    int flags =
        resting || Keys.isConnected()
            ? info.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            : info.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
    if (flags != info.flags) {
      info.flags = flags;
      setServiceInfo(info);
    }
  }

  @Override
  protected boolean onKeyEvent(KeyEvent event) {
    if (engine == null) {
      return false;
    }
    if (resting) {
      watchVolume(event);
      return false;
    }
    boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
    if (Shortcuts.take(event)) {
      return true;
    }
    engine.onKey();
    int code = event.getKeyCode();
    String own = Shortcuts.find(this, event);
    if (own != null) {
      Gesture wanted = Gesture.named(own);
      if (wanted == Gesture.NOTHING) {
        return false;
      }
      if (down && (wanted != null || event.getRepeatCount() == 0)) {
        Log.i("TalkAccessGesture", "own key " + own);
        if (wanted != null) {
          perform(wanted);
        } else if (own.startsWith(Schemes.APP)) {
          openApp(own.substring(Schemes.APP.length()));
        }
      }
      return true;
    }
    if (code == KeyEvent.KEYCODE_CTRL_LEFT || code == KeyEvent.KEYCODE_CTRL_RIGHT) {
      onCtrl(event, down);
      return false;
    }
    ctrlAt = 0;
    if (code == KeyEvent.KEYCODE_META_LEFT || code == KeyEvent.KEYCODE_META_RIGHT) {
      // Android opens something when it sees this key alone. It was part of a shortcut.
      boolean part = !down && metaUsed;
      metaUsed = false;
      return part;
    }
    boolean likeIphone = settings.layout == Settings.LIKE_IPHONE;
    if (likeIphone && engine.isInText() && !Keys.isQuick() && EditKeys.isFor(event)) {
      metaUsed = event.isMetaPressed();
      if (down) {
        KeyEvent pressed = new KeyEvent(event);
        EditKeys keys = editKeys;
        engine.onGesture(
            () -> {
              Gesture usual = keys.run(pressed) ? null : Keys.find(pressed);
              if (usual != null) {
                main.post(() -> perform(usual));
              }
            });
      }
      return true;
    }
    if (likeIphone && code == KeyEvent.KEYCODE_ESCAPE && event.hasNoModifiers()
        && !engine.isInText()) {
      if (down && event.getRepeatCount() == 0) {
        arrows.perform(Gesture.BACK);
      }
      return true;
    }
    if (event.isCtrlPressed() && event.isAltPressed() && code == KeyEvent.KEYCODE_Q) {
      if (down && event.getRepeatCount() == 0) {
        arrows.turnQuick();
      }
      return true;
    }
    if (Keys.isArrow(code) && event.hasNoModifiers()) {
      return Keys.arrow(event, engine.isInText(), arrows);
    }
    if (code == KeyEvent.KEYCODE_DPAD_UP && event.hasModifiers(KeyEvent.META_ALT_ON)
        && !Keys.isInStatus() && apps.isHome(engine.front())) {
      if (down && event.getRepeatCount() == 0) {
        engine.onGesture(this::openSearch);
      }
      return true;
    }
    if (Keys.isQuick() && engine.isInText() && !event.isAltPressed() && !event.isCtrlPressed()) {
      // The user writes.
      return false;
    }
    Rotor.Setting kind = Keys.kind(event);
    if (kind != null) {
      if (down) {
        Engine used = engine;
        boolean forward = !event.isShiftPressed();
        used.onGesture(() -> used.jump(kind, forward));
      }
      return true;
    }
    Gesture action = Keys.find(event);
    if (action == null) {
      return false;
    }
    if (down) {
      Log.i("TalkAccessGesture", "key " + action);
      perform(action);
    }
    return true;
  }

  private EditKeys editKeys;

  /** When Ctrl went down, or 0 as soon as another key belongs to it. */
  private long ctrlAt;

  private boolean metaUsed;

  /** Ctrl alone stops the speech, and the next time it goes on. */
  private void onCtrl(KeyEvent event, boolean down) {
    if (!down) {
      if (ctrlAt != 0 && event.getEventTime() - ctrlAt < 500) {
        arrows.perform(Gesture.PAUSE);
      }
      ctrlAt = 0;
    } else if (event.getRepeatCount() == 0) {
      boolean alone = (event.getMetaState()
          & (KeyEvent.META_ALT_ON | KeyEvent.META_SHIFT_ON | KeyEvent.META_META_ON)) == 0;
      ctrlAt = alone ? event.getEventTime() : 0;
      engine.onFinger();
      second.stop();
    }
  }

  private final Keys.Pair arrows =
      new Keys.Pair() {
        private Runnable waiting;

        @Override
        public void turnQuick() {
          boolean on = Keys.toggleQuick();
          speaker.play(on ? Sounds.ON : Sounds.OFF);
          speaker.say(getString(on ? R.string.quick_on : R.string.quick_off), true);
        }

        @Override
        public void perform(Gesture gesture) {
          if (gesture != null && speaker != null) {
            Log.i("TalkAccessGesture", "key " + gesture);
            ReaderService.this.perform(gesture);
          }
        }

        @Override
        public void later(Gesture gesture) {
          if (waiting != null) {
            main.removeCallbacks(waiting);
          }
          waiting = gesture == null ? null : () -> perform(gesture);
          if (waiting != null) {
            main.postDelayed(waiting, 60);
          }
        }
      };

  /** For the commands of the braille keyboard. */
  static void doNow(Gesture gesture) {
    if (current != null && current.engine != null) {
      current.perform(gesture);
    }
  }

  // ---------------------------------------------------------------- resting

  /**
   * After three presses of the side button the phone behaves as if the reader was off. It is still
   * there, because an app that is off could not hear the next three presses.
   */
  private volatile boolean resting;

  private final Runnable beSilent =
      () -> {
        if (resting && speaker != null) {
          speaker.setOff(true);
        }
      };

  private void turnRest() {
    rest(!resting);
  }

  private boolean louder;
  private boolean quieter;

  /** Both volume keys together always bring the reader back, also when the side button does not. */
  private void watchVolume(KeyEvent event) {
    boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
    if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP) {
      louder = down;
    } else if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
      quieter = down;
    }
    if (louder && quieter) {
      louder = false;
      quieter = false;
      main.post(() -> rest(false));
    }
  }

  private void rest(boolean on) {
    if (engine == null || on == resting) {
      return;
    }
    resting = on;
    Log.i("TalkAccess", "resting " + on);
    main.removeCallbacks(beSilent);
    if (on) {
      hush();
      writing.end();
      menu.close();
      motion.end();
      if (curtain.isOn()) {
        curtain.toggle();
      }
      captions.set(false);
      speaker.sayAlways(getString(R.string.reader_rests));
      main.postDelayed(beSilent, 6000);
    } else {
      speaker.setOff(false);
      captions.set(settings.captions);
      motion.start();
    }
    useOwnTouch(!on && settings.ownTouch && !left);
    synchronized (this) {
      AccessibilityServiceInfo info = getServiceInfo();
      if (info != null) {
        int touch = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
        info.flags = on ? info.flags & ~touch : info.flags | touch;
        if (on) {
          info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        }
        setServiceInfo(info);
      }
    }
    if (!on) {
      askForKeys();
      speaker.play(Sounds.ON);
      speaker.sayAlways(getString(R.string.welcome));
      engine.onScreen(true);
    }
  }

  // ---------------------------------------------------------------- the braille keyboard

  /** Null while the reader is off. Used on the main thread. */
  private static ReaderService current;

  /** The keyboard that was used before the braille one. */
  private static final String USUAL = "usual_keyboard";

  static void sayNow(String text) {
    if (current != null && current.speaker != null) {
      current.speaker.say(text, true);
    }
  }

  /** The fingers in this area belong to the window there. Null gives them back to the reader. */
  static void leaveTouches(Region area) {
    if (current == null || current.engine == null) {
      return;
    }
    // Android asks our own touch first, so it must step aside.
    current.left = area != null;
    current.useOwnTouch(area == null && current.settings.ownTouch);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      Region used = area == null ? new Region() : area;
      current.setTouchExplorationPassthroughRegion(Display.DEFAULT_DISPLAY, used);
      current.setGestureDetectionPassthroughRegion(Display.DEFAULT_DISPLAY, used);
      return;
    }
    // The engine also sets these options, on its own thread.
    synchronized (current) {
      AccessibilityServiceInfo info = current.getServiceInfo();
      if (info != null) {
        int touch = AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
        info.flags = area == null ? info.flags | touch : info.flags & ~touch;
        current.setServiceInfo(info);
      }
    }
  }

  /** Goes back to the keyboard that was there before. Returns false when Android must ask. */
  static boolean usualKeyboard() {
    if (current == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      return false;
    }
    String usual = current.settings.stored.getString(USUAL, "");
    return !usual.isEmpty() && current.getSoftKeyboardController().switchToInputMethod(usual);
  }

  private void switchBraille() {
    String own = new ComponentName(this, BrailleKeyboard.class).flattenToShortString();
    String now =
        String.valueOf(
            android.provider.Settings.Secure.getString(
                getContentResolver(),
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
    if (now.equals(own)) {
      if (!usualKeyboard()) {
        showKeyboards();
      }
      return;
    }
    InputMethodManager keyboards = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    boolean enabled = false;
    for (InputMethodInfo keyboard : keyboards.getEnabledInputMethodList()) {
      enabled |= keyboard.getId().equals(own);
    }
    if (!enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      enabled =
          getSoftKeyboardController().setInputMethodEnabled(own, true)
              == SoftKeyboardController.ENABLE_IME_SUCCESS;
    }
    if (!enabled) {
      speaker.say(getString(R.string.braille_enable), true);
      open(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS));
      return;
    }
    settings.stored.edit().putString(USUAL, now).apply();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        && getSoftKeyboardController().switchToInputMethod(own)) {
      speaker.say(getString(R.string.braille_ready), true);
    } else {
      showKeyboards();
    }
  }

  private void showKeyboards() {
    ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
  }

  // ---------------------------------------------------------------- the fingers

  private void useOwnTouch(boolean own) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
      return;
    }
    if (own && fingers == null) {
      Fingers created = new Fingers(this, new FingerOwner());
      askForPassing(true);
      created.start();
      fingers = created;
    } else if (!own && fingers != null) {
      ((Fingers) fingers).stop();
      fingers = null;
      askForPassing(false);
    }
  }

  /**
   * Without this flag Android never ends the moving of the screen with two fingers, and then no
   * finger does anything any more.
   */
  private synchronized void askForPassing(boolean on) {
    AccessibilityServiceInfo info =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? getServiceInfo() : null;
    if (info != null) {
      int flag = AccessibilityServiceInfo.FLAG_REQUEST_2_FINGER_PASSTHROUGH;
      info.flags = on ? info.flags | flag : info.flags & ~flag;
      setServiceInfo(info);
    }
  }

  private final Runnable keepUpright = this::keepUpright;

  /** Whether the alarm ends now. It takes the clock a moment. */
  private boolean isQuietSoon() {
    for (int i = 0; i < 10 && Alarm.isRinging(this); i++) {
      SystemClock.sleep(50);
    }
    return !Alarm.isRinging(this);
  }

  private void stopAlarm(Engine used) {
    used.onGesture(
        () -> {
          boolean pressed = Alarm.stop(this, used.notices.alarm());
          boolean stopped = pressed && isQuietSoon();
          if (pressed && !stopped) {
            // The notification was from an older alarm.
            stopped = Alarm.stop(this, null) && isQuietSoon();
          }
          speaker.say(
              getString(stopped ? R.string.alarm_stopped : R.string.alarm_rings), true);
        });
  }

  /** Copies what the reader said last, like three fingers with four taps on the iPhone. */
  private void copySpoken() {
    String done = getString(R.string.copied);
    if (!speaker.last().equals(done)) {
      spoken = speaker.last();
    }
    boolean copied = Clips.get(this).copy(spoken);
    speaker.play(copied ? Sounds.COPY : Sounds.EDGE);
    speaker.say(copied ? done : getString(R.string.no_text), true);
  }

  /** The frame around the item, for somebody who sees a little. */
  private void drawFrame() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || settings.bigFrame == bigFrame) {
      return;
    }
    AccessibilityManager usual = getSystemService(AccessibilityManager.class);
    if (frameWidth == 0) {
      frameWidth = Math.max(1, usual.getAccessibilityFocusStrokeWidth());
    }
    bigFrame = settings.bigFrame;
    setAccessibilityFocusAppearance(
        bigFrame ? 4 * frameWidth : frameWidth, usual.getAccessibilityFocusColor());
  }

  /** Three fingers down on the home screen search the phone, like on the iPhone. */
  private boolean openSearch() {
    if (settings.layout != Settings.LIKE_IPHONE) {
      return false;
    }
    if (!apps.isHome(engine.front())) {
      // The news about a window can be lost, so the window itself is asked too.
      AccessibilityNodeInfo root = getRootInActiveWindow();
      if (root == null || !apps.isHome(String.valueOf(root.getPackageName()))) {
        return false;
      }
    }
    Intent finder = getPackageManager().getLaunchIntentForPackage("com.samsung.android.app.galaxyfinder");
    return finder != null && open(finder)
        || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            && performGlobalAction(GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS)
        || open(new Intent(Intent.ACTION_ALL_APPS));
  }

  /** Games that get the fingers themselves may turn the screen. */
  /** The engine knows another app in front. When it is busy, that comes late. */
  void onFront() {
    main.post(keepUpright);
  }

  private void keepUpright() {
    if (engine == null) {
      return;
    }
    apps.onFront(engine.front());
    settings.setApp(engine.front());
    upright.set(
        settings.upright && !settings.isDirect(engine.front()));
  }

  /** Whether an app can get the fingers as they are. */
  boolean canPass() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && fingers != null;
  }

  private final class FingerOwner implements Fingers.Owner {
    @Override
    public boolean isDirect(int x, int y) {
      if (engine == null || menu.isShowing()) {
        return false;
      }
      // The keyboard has its own setting, also over a game.
      return !engine.isTyping(x, y) && settings.isDirect(engine.front());
    }

    @Override
    public boolean isOtherKey(int x, int y) {
      return engine != null && engine.typing().isOther(x, y);
    }

    @Override
    public boolean isDirectKey(int x, int y) {
      return engine != null && settings.keys == Settings.KEYS_DIRECT && engine.isTyping(x, y)
          && !menu.isShowing();
    }

    @Override
    public void onDirectDown(int x, int y) {
      onKeysEnd();
      Typing.Key key = engine == null ? null : engine.typing().at(x, y);
      if (key != null) {
        sayOrWait(key, false);
      }
    }

    @Override
    public void onDirectEnd() {
      main.removeCallbacks(sayKey);
    }

    @Override
    public void onDirectKey(int x, int y, boolean held) {
      Typing.Key key = engine == null ? null : engine.typing().at(x, y);
      main.removeCallbacks(sayKey);
      if (key != null && held) {
        heldKey = key;
        engine.holdKey(key, () -> passKey(key));
      } else if (key != null) {
        engine.press(key);
      }
    }

    @Override
    public boolean isWriting() {
      return writing.isOn();
    }

    @Override
    public void onLine(List<float[]> line) {
      writing.onLine(line);
    }

    @Override
    public boolean wantsThird() {
      return settings.thirdTap && settings.layout == Settings.LIKE_IPHONE && engine != null
          && (engine.isHoldable() || PracticeActivity.open);
    }

    @Override
    public boolean onPinch(boolean apart) {
      if (engine == null || settings.layout != Settings.LIKE_IPHONE || !engine.isInText()) {
        return false;
      }
      Engine used = engine;
      used.onGesture(() -> used.select(apart));
      return true;
    }

    @Override
    public void onSplitTap() {
      Log.i("TalkAccessGesture", "split tap");
      perform(Gesture.CLICK);
    }

    @Override
    public void onGesture(int gesture, float startX) {
      if (writing.isOn() && !PracticeActivity.open && writing.onGesture(gesture)) {
        Log.i("TalkAccessGesture", "writing " + gesture);
        return;
      }
      int edge = 0;
      if (gesture == GESTURE_SWIPE_RIGHT && startX < EDGE) {
        edge = Schemes.EDGE_LEFT;
      } else if (gesture == GESTURE_SWIPE_LEFT && startX > 1 - EDGE) {
        edge = Schemes.EDGE_RIGHT;
      }
      if (gesture == GESTURE_DOUBLE_TAP_AND_HOLD && engine != null && !PracticeActivity.open
          && schemes.find(engine.app(), gesture, 0) == null) {
        Log.i("TalkAccessGesture", String.valueOf(Gesture.LONG_CLICK));
        engine.hold(
            canPass(),
            place ->
                main.post(
                    () -> {
                      if (!canPass() || engine == null) {
                        return;
                      }
                      Fingers used = (Fingers) fingers;
                      Engine held = engine;
                      used.whenHeld(
                          held.isHoldable() ? STAY_MS : STAY_SHORT_MS,
                          () -> {
                            Log.i("TalkAccessGesture", "the app feels the finger");
                            speaker.play(Sounds.HOLD);
                            used.passHold(place);
                          },
                          () -> {
                            Log.i("TalkAccessGesture", "held, and lifted");
                            held.onGesture(() -> held.click(true));
                          });
                    }));
        return;
      }
      onGestureId(gesture, edge);
    }

    @Override
    public void onTap(int x, int y) {
      if (engine == null) {
        return;
      }
      Typing.Key key = lastKey;
      onKeysEnd();
      if (key != null) {
        engine.press(key);
        return;
      }
      int before = engine.hovers();
      if (engine.isTyping(x, y) || !canPass() || !((Fingers) fingers).passTap()) {
        engine.focusAt(x, y);
        return;
      }
      main.postDelayed(
          () -> {
            if (engine != null && engine.hovers() == before) {
              engine.focusAt(x, y);
            }
          },
          TAP_ANSWER_MS);
    }

    @Override
    public boolean isInstant(int x, int y) {
      return engine != null
          && (engine.isTyping(x, y) && settings.keys == Settings.KEYS_LIFT
              || engine.typing().isOnApp(x, y));
    }

    private Typing.Key lastKey;

    private static final long KEY_HOLD_MS = 700;

    /** Who stays longer wants to drag the item, or to record as long as the finger is there. */
    private static final long STAY_MS = 1300;

    /** Nothing says that this item can be held, so most of all the finger itself is wanted. */
    private static final long STAY_SHORT_MS = 800;

    private static final long KEY_SAY_MS = 180;

    private Typing.Key keyToSay;

    private final Runnable sayKey =
        () -> {
          if (engine != null && keyToSay != null) {
            engine.typing().say(keyToSay);
          }
        };

    /** The key that was held in this touch, or NO_KEY when the finger has left it. */
    private Object heldKey;

    private final Object NO_KEY = new Object();

    private final Runnable holdKey =
        () -> {
          Typing.Key key = lastKey;
          if (key == null || engine == null || !(fingers instanceof Fingers)
              || !((Fingers) fingers).isSliding()) {
            return;
          }
          heldKey = key;
          engine.holdKey(key, () -> passKey(key));
        };

    /** Only the keyboard knows the other letters, so it gets the finger that is still there. */
    private void passKey(Typing.Key key) {
      main.post(
          () -> {
            Fingers used = fingers instanceof Fingers ? (Fingers) fingers : null;
            if (used != null && (used.isSliding() || used.isHoldingDirect())
                && (heldKey == key || heldKey == NO_KEY)) {
              speaker.play(Sounds.HOLD);
              onKeysEnd();
              engine.typing().onGiven();
              ((Fingers) fingers).passKey();
            }
          });
    }

    @Override
    public void onKeysEnd() {
      main.removeCallbacks(holdKey);
      main.removeCallbacks(sayKey);
      keyToSay = null;
      heldKey = null;
      lastKey = null;
    }

    private void sayOrWait(Typing.Key key, boolean looking) {
      main.removeCallbacks(sayKey);
      boolean letters =
          settings.echo == Settings.ECHO_LETTERS || settings.echo == Settings.ECHO_BOTH;
      if (letters || looking) {
        engine.typing().say(key);
      } else {
        // Who does not want letters hears a key only when the finger stays on it. In fast typing
        // some of them would be cut off and others not.
        engine.typing().expect(key);
        keyToSay = key;
        main.postDelayed(sayKey, KEY_SAY_MS);
      }
    }

    @Override
    public boolean onKey(int x, int y) {
      if (engine == null || settings.keys != Settings.KEYS_LIFT || !engine.isTyping(x, y)) {
        lastKey = null;
        return false;
      }
      Typing.Key key = engine.typing().at(x, y);
      if (key != null && key != lastKey) {
        sayOrWait(key, lastKey != null);
      }
      if (key != lastKey) {
        // After another key was held, the finger looks for one of its letters.
        heldKey = heldKey == null ? null : NO_KEY;
        main.removeCallbacks(holdKey);
        if (key != null && heldKey == null) {
          main.postDelayed(holdKey, KEY_HOLD_MS);
        }
      }
      lastKey = key;
      return key != null;
    }

    @Override
    public void onKeyLeft() {
      Typing.Key key = lastKey;
      boolean stays = key != null && key == heldKey;
      onKeysEnd();
      // A finger that is lifted from the held key leaves the other letters open.
      if (key != null && engine != null && !stays) {
        engine.press(key);
      }
    }

    @Override
    public boolean isOnAppKeys(int x, int y) {
      return engine != null && engine.typing().isOnApp(x, y);
    }

    @Override
    public void onFirstFinger() {
      onKeysEnd();
      writing.onFinger();
      if (engine != null) {
        engine.fingerLanded();
      }
    }
  }

  /** On the lock screen the home gesture opens the lock, like on an iPhone. */
  private boolean openLock() {
    KeyguardManager lock = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
    if (lock == null || !lock.isKeyguardLocked() || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
      return false;
    }
    android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
    Path up = new Path();
    up.moveTo(screen.widthPixels / 2f, screen.heightPixels * 0.8f);
    up.lineTo(screen.widthPixels / 2f, screen.heightPixels * 0.15f);
    return dispatchGesture(
        new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(up, 0, 220))
            .build(),
        null,
        null);
  }

  // ---------------------------------------------------------------- the fastest voice

  private static final long VOICE_TEST_MS = 25_000;

  /** Which voices were there when they were measured. */
  private static final String VOICES_MEASURED = "voices_measured";

  private final Runnable lookForVoice = this::lookForVoice;

  /** Measures the voices once, and again when there is another one. */
  private void lookForVoice() {
    if (speaker == null || !settings.voiceAuto || !Store.isUnlocked(this)
        || !settings.stored.getString(Settings.VOICE, "").isEmpty()) {
      return;
    }
    List<String> names = new ArrayList<>();
    for (ResolveInfo voice :
        getPackageManager().queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"), 0)) {
      names.add(voice.serviceInfo.packageName);
    }
    Collections.sort(names);
    String language = Locale.getDefault().getLanguage();
    String all = names + language;
    if (names.size() < 2 || voiceTest != null
        || all.equals(settings.stored.getString(VOICES_MEASURED, ""))) {
      return;
    }
    voiceTest =
        new VoiceTest(
            this,
            names,
            getString(R.string.about),
            times -> {
              voiceTest = null;
              useFastest(names, times, all);
            });
    voiceTest.setLanguage(new Locale(language));
    voiceTest.start();
  }

  private void useFastest(List<String> names, int[] times, String all) {
    int best = -1;
    for (int i = 0; i < times.length; i++) {
      if (times[i] >= 0 && (best < 0 || times[i] < times[best])) {
        best = i;
      }
    }
    if (best < 0 || speaker == null) {
      return;
    }
    String name = names.get(best);
    boolean other = !name.equals(settings.voice);
    settings.stored.edit()
        .putString(Settings.VOICE_FAST, name).putString(VOICES_MEASURED, all).apply();
    settings.reload();
    if (other) {
      String label = name;
      try {
        label = String.valueOf(
            getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(name, 0)));
      } catch (PackageManager.NameNotFoundException e) {
        Log.i("TalkAccess", "no name for the voice");
      }
      speaker.say(getString(R.string.voice_fastest, label, times[best]), false);
    }
  }

  private void hush() {
    if (engine != null) {
      engine.stopReading();
      second.stop();
    }
  }

  private final class TimerSpeech implements Timers.Listener {
    @Override
    public void onSleep() {
      if (engine == null) {
        return;
      }
      engine.stopReading();
      AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
      if (audio.isMusicActive()) {
        int key = KeyEvent.KEYCODE_MEDIA_PAUSE;
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
      }
      Log.i("TalkAccessGesture", "timer: sleep");
    }

    @Override
    public void onOver(int minutes) {
      if (speaker != null) {
        speaker.play(Sounds.CLOCK);
        speaker.say(getString(R.string.timer_over, minutes), true);
      }
    }

    @Override
    public void onHour() {
      sayTime();
    }
  }

  Timers timers() {
    return timers;
  }

  private void stopParts() {
    useOwnTouch(false);
    if (timers != null) {
      timers.close();
    }
    if (motion != null) {
      motion.end();
    }
    if (textReader != null) {
      textReader.close();
      watcher.close();
      marks.close();
    }
    if (assistant != null) {
      assistant.close();
    }
    if (menu != null) {
      menu.close();
    }
    if (curtain != null) {
      curtain.close();
      upright.set(false);
      captions.set(false);
    }
    if (second != null) {
      second.close();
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
    if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        && String.valueOf(event.getPackageName()).toLowerCase(Locale.ROOT).contains("camera")) {
      sideKey.camera();
    }
    if (engine != null && !resting) {
      engine.onEvent(event);
      if (event.getEventType() == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
        main.removeCallbacks(lookForWriting);
        main.postDelayed(lookForWriting, 400);
      }
      if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
        // Another app may be in front now.
        main.removeCallbacks(keepUpright);
        main.postDelayed(keepUpright, 300);
      }
    }
  }

  /** Shaking the phone takes back a change only while a keyboard is there. */
  private final Runnable lookForWriting =
      () -> {
        if (engine != null && motion != null) {
          motion.setWriting(engine.typing().window() >= 0);
        }
      };

  @Override
  public void onInterrupt() {
    if (speaker != null) {
      speaker.stop();
    }
  }

  @Override
  public boolean onGesture(AccessibilityGestureEvent event) {
    int gesture = event.getGestureId();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && fingers != null) {
      ((Fingers) fingers).again();
    }
    return onGestureId(gesture, edge(event, gesture));
  }

  @Override
  @SuppressWarnings("deprecation")
  protected boolean onGesture(int gesture) {
    return onGestureId(gesture, 0);
  }

  /** The edge where a swipe to the middle began, or 0. */
  private int edge(AccessibilityGestureEvent event, int gesture) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
        || gesture != GESTURE_SWIPE_RIGHT && gesture != GESTURE_SWIPE_LEFT
        || schemes == null || !schemes.usesEdges() || event.getMotionEvents().isEmpty()) {
      return 0;
    }
    float x = event.getMotionEvents().get(0).getRawX();
    float width = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds().width();
    if (gesture == GESTURE_SWIPE_RIGHT) {
      return x < width * EDGE ? Schemes.EDGE_LEFT : 0;
    }
    return x > width * (1 - EDGE) ? Schemes.EDGE_RIGHT : 0;
  }

  boolean open(Intent intent) {
    try {
      startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      return true;
    } catch (ActivityNotFoundException | SecurityException e) {
      return false;
    }
  }

  void openApp(String name) {
    Intent intent = getPackageManager().getLaunchIntentForPackage(name);
    if (intent == null || !open(intent)) {
      speaker.say(getString(R.string.app_gone), true);
    }
  }

  private boolean onGestureId(int gesture, int edge) {
    if (engine == null) {
      return false;
    }
    String changed = schemes.find(engine.app(), gesture, edge);
    if (PracticeActivity.open) {
      return practise(gesture, edge, changed);
    }
    if (changed != null && changed.startsWith(Schemes.APP)) {
      Log.i("TalkAccessGesture", changed);
      openApp(changed.substring(Schemes.APP.length()));
      return true;
    }
    Gesture action =
        changed == null
            ? Gesture.of(gesture, settings.movement, settings.layout)
            : Gesture.named(changed);
    Log.i("TalkAccessGesture", String.valueOf(action));
    return action != null && perform(action);
  }

  /** Only says what the gesture does. Going back leaves the practice. */
  private boolean practise(int gesture, int edge, String changed) {
    Gesture action =
        changed == null
            ? Gesture.of(gesture, settings.movement, settings.layout)
            : Gesture.named(changed);
    int place = Schemes.place(gesture, edge);
    String name = place < 0 ? "" : getResources().getStringArray(R.array.gesture_names)[place] + ": ";
    String[] actions = getResources().getStringArray(R.array.action_names);
    Log.i("TalkAccessGesture", "practice " + action);
    speaker.say(
        name + actions[(action == null ? Gesture.NOTHING : action).ordinal()], true);
    if (action == Gesture.BACK) {
      performGlobalAction(GLOBAL_ACTION_BACK);
    }
    return true;
  }

  /** Does what a gesture, the menu or a spoken sentence asks for. */
  boolean perform(Gesture action) {
    gestureCount++;
    if (engine == null || resting || action == Gesture.NOTHING) {
      return true;
    }
    if (action.global == 0) {
      Stopwatch.gesture();
    }
    if (action == Gesture.BACK) {
      if (engine.pieces.isOn()) {
        engine.onGesture(() -> engine.pieces.end());
        return true;
      }
      speaker.play(Sounds.BACK);
    }
    second.stop();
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
      case COPY_SPOKEN:
        copySpoken();
        return true;
      case PRACTICE:
        startActivity(
            new Intent(this, PracticeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        return true;
      case APP_BEFORE:
      case APP_AFTER:
        String app = apps.step(action == Gesture.APP_BEFORE);
        if (app == null) {
          speaker.play(Sounds.EDGE);
          speaker.say(getString(R.string.no_more_apps), true);
        } else {
          openApp(app);
        }
        return true;
      case GROUP_IN:
        used.onGesture(() -> used.groups.enter(true));
        break;
      case GROUP_OUT:
        used.onGesture(() -> used.groups.enter(false));
        break;
      case CUT:
        used.onGesture(() -> used.edit(AccessibilityNodeInfo.ACTION_CUT));
        break;
      case PASTE:
        used.onGesture(() -> used.edit(AccessibilityNodeInfo.ACTION_PASTE));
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
              String item = used.itemText();
              opened = used.here();
              String key = action == Gesture.MENU ? used.itemKey() : "";
              main.post(
                  () -> {
                    if (action == Gesture.MENU) {
                      shown.open(editor, spoken, item, key);
                    } else {
                      shown.openClips(editor);
                    }
                  });
            });
        break;
      case NEXT_HEADING:
        used.onGesture(() -> used.moveTo(Nodes::isHeading, true));
        break;
      case PREVIOUS_HEADING:
        used.onGesture(() -> used.moveTo(Nodes::isHeading, false));
        break;
      case PAGE_NEXT:
        used.onGesture(() -> used.page(true, () -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)));
        break;
      case PAGE_PREVIOUS:
        used.onGesture(
            () -> {
              if (!openSearch()) {
                used.page(false, () -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS));
              }
            });
        break;
      case ITEMS:
        menu.collectItems();
        break;
      case REPEAT:
        speaker.say(speaker.last(), true);
        return true;
      case TRANSLATE:
        Menu translating = menu;
        used.onGesture(
            () -> {
              String text = used.itemText();
              main.post(() -> translating.translate(text));
            });
        break;
      case OCR_ITEM:
      case OCR_SCREEN:
        Menu reading = menu;
        used.onGesture(
            () -> {
              Rect place = action == Gesture.OCR_ITEM ? used.itemPlace() : null;
              main.post(() -> reading.readPicture(place));
            });
        break;
      case DESCRIBE:
        Menu describing = menu;
        used.onGesture(
            () -> {
              Rect place = used.itemPlace();
              main.post(
                  () -> {
                    if (place == null) {
                      speaker.say(getString(R.string.no_text), true);
                    } else {
                      describing.describe(place);
                    }
                  });
            });
        break;
      case EXPLORE:
        Menu exploring = menu;
        used.onGesture(
            () -> {
              Rect place = used.itemPlace();
              main.post(() -> exploring.explore(place));
            });
        break;
      case ASK:
        Menu asking = menu;
        used.onGesture(
            () -> {
              Rect place = used.itemPlace();
              main.post(() -> asking.askAbout(place));
            });
        break;
      case SURROUNDINGS:
        if (CameraActivity.open) {
          performGlobalAction(GLOBAL_ACTION_BACK);
        } else {
          menu.openCamera();
        }
        return true;
      case WRITE:
        main.post(writing::toggle);
        return true;
      case UNDO:
        used.onGesture(() -> used.undo(true));
        break;
      case REDO:
        used.onGesture(() -> used.undo(false));
        break;
      case DICTATE:
        dictate();
        return true;
      case STATUS:
        used.onGesture(() -> used.goOrStop(Look.statusBar(this)));
        break;
      case PIECES:
        used.onGesture(used::splitItem);
        break;
      case WATCH:
        used.onGesture(watcher::turn);
        break;
      case MARKS:
        Menu shows = menu;
        Bookmarks asked = marks;
        asked.ask(here -> shows.showMarks(asked, here));
        break;
      case READ_ALL:
        used.onGesture(used::readAll);
        break;
      case ROTOR_SETTING_BACK:
        used.onGesture(() -> used.chooseRotor(-1));
        break;
      case ASSISTANT:
        assistant.start();
        return true;
      case CALL_OR_MEDIA:
        speaker.stop();
        if (Alarm.isRinging(this)) {
          stopAlarm(used);
          return true;
        }
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (settings.layout == Settings.LIKE_IPHONE && used.typing().window() >= 0
            && audio.getMode() == AudioManager.MODE_NORMAL) {
          assistant.dictate();
          return true;
        }
        answerOrPlay();
        return true;
      case PASS:
        if (canPass()) {
          ((Fingers) fingers).passNext();
          speaker.say(getString(R.string.pass_now), true);
        } else {
          speaker.say(getString(R.string.pass_old), true);
        }
        return true;
      case PAUSE:
        used.onGesture(used::pause);
        break;
      case PLACE:
        used.onGesture(used::sayWhere);
        break;
      case PAGE_RIGHT:
        used.onGesture(() -> used.pageAside(true));
        break;
      case PAGE_LEFT:
        used.onGesture(() -> used.pageAside(false));
        break;
      case LABEL:
        Menu naming = menu;
        used.onGesture(
            () -> {
              String key = used.itemKey();
              main.post(() -> naming.askName(key));
            });
        break;
      case HOME:
      case RECENTS:
        // The lock screen has no apps to choose from.
        if (!openLock()) {
          performGlobalAction(action.global);
        }
        return true;
      case BRAILLE:
        switchBraille();
        return true;
      case CURTAIN:
        turnCurtain();
        return true;
      case SCREENSHOT:
        if (curtain.isOn()) {
          curtain.lift();
          main.postDelayed(() -> performGlobalAction(action.global), 200);
          curtain.putBack(1500);
        } else {
          performGlobalAction(action.global);
        }
        return true;
      case SETTINGS:
        menu.openSettings();
        return true;
      case TIME:
        sayTime();
        return true;
      case SILENT:
        boolean on = speaker.toggleSilent();
        speaker.play(on ? Sounds.ON : Sounds.OFF);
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

  /** A double tap on a text with several links. */
  void chooseLink(java.util.List<Links.Link> links) {
    main.post(() -> menu.chooseLink(links));
  }

  /** The app that an icon on the home screen stands for, or null. */
  String appOf(AccessibilityNodeInfo item) {
    return apps == null ? null : apps.ofIcon(item);
  }

  void shareApp(String app, boolean file) {
    main.post(() -> menu.shareApp(app, file));
  }

  /** What can be done with a piece of a text. */
  void showPart(Pieces.Part part) {
    main.post(() -> menu.showPart(part));
  }

  void dictate() {
    main.post(() -> assistant.dictate());
  }

  Curtain curtain() {
    return curtain;
  }

  void turnCurtain() {
    if (!curtain.isSupported()) {
      speaker.say(getString(R.string.curtain_old), true);
      return;
    }
    boolean on = curtain.toggle();
    speaker.play(on ? Sounds.ON : Sounds.OFF);
    speaker.say(getString(on ? R.string.curtain_on : R.string.curtain_off), true);
  }

  /** Takes a call that rings, ends one, or else plays and pauses, like the button of a headset. */
  private void answerOrPlay() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        && performGlobalAction(GLOBAL_ACTION_KEYCODE_HEADSETHOOK)) {
      return;
    }
    AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
    int mode = audio.getMode();
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canAnswer(this) && callByTelecom(mode)) {
      return;
    }
    boolean call = mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL;
    int key = call ? KeyEvent.KEYCODE_HEADSETHOOK : KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
    audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
  }

  /** Before Android 12 the reader needs the permission of the user to answer a call. */
  static boolean canAnswer(Context context) {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        && context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS)
            == PackageManager.PERMISSION_GRANTED;
  }

  @SuppressWarnings({"deprecation", "MissingPermission"})
  private boolean callByTelecom(int mode) {
    TelecomManager calls = (TelecomManager) getSystemService(TELECOM_SERVICE);
    if (calls == null) {
      return false;
    }
    if (mode == AudioManager.MODE_RINGTONE) {
      calls.acceptRingingCall();
      return true;
    }
    return mode == AudioManager.MODE_IN_CALL && calls.endCall();
  }

  void sayTime() {
    if (resting) {
      return;
    }
    if (speaker != null) {
      speaker.play(Sounds.CLOCK);
    }
    if (second != null) {
      second.say(SecondVoice.FOR_STATUS, time(), true);
    }
  }

  private String time() {
    BatteryManager battery = (BatteryManager) getSystemService(BATTERY_SERVICE);
    int level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    String time = DateFormat.getTimeFormat(this).format(new Date());
    return getString(R.string.time, time, level);
  }
}
