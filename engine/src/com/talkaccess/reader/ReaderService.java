/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityGestureEvent;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.Manifest;
import android.content.pm.PackageManager;
import android.telecom.TelecomManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import com.talkaccess.ext.ExtensionManager;
import java.util.Date;

/** The part that Android talks to. It only passes the work on, so it is always free. */
public final class ReaderService extends AccessibilityService {

  private static final long STUCK_MS = 1500;

  /** The part of the width that belongs to each edge. */
  private static final float EDGE = 0.07f;

  private static final long UPDATE_FIRST_MS = 60_000;
  private static final long UPDATE_EVERY_MS = 24L * 60 * 60 * 1000;

  static volatile boolean running;

  private final Handler main = new Handler(Looper.getMainLooper());
  private Speaker speaker;
  private SecondVoice second;
  private Engine engine;
  private Menu menu;
  private TextReader textReader;
  private Curtain curtain;
  private Assistant assistant;
  private ExtensionManager extensions;
  private Settings settings;
  private Schemes schemes;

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
            second.say(
                SecondVoice.FOR_STATUS,
                DateFormat.getTimeFormat(context).format(new Date()),
                false);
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
    schemes = Schemes.get(this);
    speaker = new Speaker(this);
    second = new SecondVoice(this, speaker);
    engine = new Engine(this, speaker, second);
    Labels.load(this);
    curtain = new Curtain(this);
    textReader = new TextReader(this, curtain);
    menu = new Menu(this, speaker, engine, textReader);
    assistant = new Assistant(this, speaker, second, engine);
    extensions = new ExtensionManager(new Extensions(this, speaker, engine, textReader));
    AccessibilityServiceInfo info = getServiceInfo();
    if (info != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      // Android's own double tap can press twice when a window closes under it.
      info.flags |=
          AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES
              | AccessibilityServiceInfo.FLAG_SERVICE_HANDLES_DOUBLE_TAP;
      setServiceInfo(info);
    }
    schemes.listen(this::askForTouches);
    askForTouches();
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
    if (second != null) {
      second.close();
    }
    // Leaves the voice a moment to say it.
    menu.close();
    curtain.close();
    assistant.close();
    extensions.shutdown();
    textReader.close();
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

  /** Android tells where a swipe began only when somebody asks. Most users do not need it. */
  private void askForTouches() {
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

  private void stopParts() {
    if (extensions != null) {
      extensions.shutdown();
      textReader.close();
    }
    if (assistant != null) {
      assistant.close();
    }
    if (menu != null) {
      menu.close();
    }
    if (curtain != null) {
      curtain.close();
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
    int gesture = event.getGestureId();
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

  boolean obey(String sentence) {
    return assistant != null && assistant.obey(sentence);
  }

  void openApp(String name) {
    Intent intent = getPackageManager().getLaunchIntentForPackage(name);
    if (intent == null) {
      speaker.say(getString(R.string.app_gone), true);
    } else {
      startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
  }

  private boolean onGestureId(int gesture, int edge) {
    if (engine == null) {
      return false;
    }
    String changed = schemes.find(engine.app(), gesture, edge);
    if (changed != null && changed.startsWith(Schemes.APP)) {
      Log.i("TalkAccessGesture", changed);
      openApp(changed.substring(Schemes.APP.length()));
      return true;
    }
    if (changed != null && changed.startsWith(Schemes.RUN)) {
      Log.i("TalkAccessGesture", changed);
      extensions.runValue(changed.substring(Schemes.RUN.length()), extensions.host().focus());
      return true;
    }
    Gesture action =
        changed == null ? Gesture.of(gesture, settings.movement) : Gesture.named(changed);
    Log.i("TalkAccessGesture", String.valueOf(action));
    return action != null && perform(action);
  }

  /** Does what a gesture, the menu or a spoken sentence asks for. */
  boolean perform(Gesture action) {
    if (engine == null || action == Gesture.NOTHING) {
      return true;
    }
    if (action.global == 0) {
      Stopwatch.gesture();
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
        used.onGesture(() -> used.page(true));
        break;
      case PAGE_PREVIOUS:
        used.onGesture(() -> used.page(false));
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
      case EXTENSIONS:
        menu.openExtensions();
        return true;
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
        answerOrPlay();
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

  void turnCurtain() {
    if (!curtain.isSupported()) {
      speaker.say(getString(R.string.curtain_old), true);
      return;
    }
    speaker.say(getString(curtain.toggle() ? R.string.curtain_on : R.string.curtain_off), true);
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
