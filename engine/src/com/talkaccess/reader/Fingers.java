/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.TouchInteractionController;
import android.annotation.TargetApi;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;
import android.view.WindowManager;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Takes the fingers from Android, which knows no turning of two fingers, and gives them to {@link
 * Touches}. Looking around with one finger and moving the screen stay with Android. If something
 * goes wrong here, Android gets all of it back. Runs on the main thread.
 */
@TargetApi(Build.VERSION_CODES.TIRAMISU)
final class Fingers implements TouchInteractionController.Callback, Touches.Listener {

  interface Owner {
    void onGesture(int gesture, float startX);

    void onTap(int x, int y);

    boolean isInstant(int x, int y);

    /** Says the key under the finger. Returns false when the keys are not known. */
    boolean onKey(int x, int y);

    /** The finger has left the key where it was last. */
    void onKeyLeft();

    /** The fingers do something else now, so nothing is typed. */
    void onKeysEnd();

    /** Whether the finger is on a keyboard of an app that types when the finger is lifted. */
    boolean isOnAppKeys(int x, int y);

    /** A finger lands on an empty screen. */
    void onFirstFinger();

    /** Whether the app in front gets the fingers as they are, like a game. */
    boolean isDirect(int x, int y);

    /** Whether here is one of the other letters of a held key. */
    boolean isOtherKey(int x, int y);

    /** Whether a key here types at once, without being heard first. */
    boolean isDirectKey(int x, int y);

    /** A finger has landed on the key at this place. */
    void onDirectDown(int x, int y);

    /** A finger has pressed the key at this place, or stays on it. */
    void onDirectKey(int x, int y, boolean held);

    /** The finger was lifted, but not soon enough to mean the key. */
    void onDirectEnd();

    boolean wantsThird();

    boolean onPinch(boolean apart);

    boolean isWriting();

    void onLine(List<float[]> line);

    /** One finger rests on an item, and another one taps. */
    void onSplitTap();
  }

  private static final long ASK_AGAIN_MS = 4000;

  private final AccessibilityService service;
  private final Owner owner;
  private final TouchInteractionController controller;
  private final Touches touches = new Touches(this);
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable check = () -> guard(() -> touches.check(SystemClock.uptimeMillis()));
  private float perCm = 160;
  private float height;
  private static final long SPLIT_TAP_MS = 200;

  /** Fingers at the upper and the lower edge always belong to the reader, to get out of a game. */
  private static final float EDGE_CM = 0.7f;

  private final Runnable splitTap = () -> guard(this::endSplitTap);
  private boolean passNext;

  /** The finger slides over the keys of the keyboard. Android is not asked for that. */
  private boolean sliding;

  private boolean onKeys;

  /** A keyboard inside an app waits for a finger that looks around. A swipe begins faster. */
  private static final long APP_KEYS_MS = 45;

  private final Runnable appKeys = () -> guard(this::startOnAppKeys);
  private int lastX;
  private int lastY;
  private boolean started;
  private boolean heard;

  /** Android sometimes forgets while the reader starts that it must ask us. */
  private final Runnable askAgain =
      () -> {
        if (started && !heard) {
          again();
        }
      };

  Fingers(AccessibilityService service, Owner owner) {
    this.service = service;
    this.owner = owner;
    controller = service.getTouchInteractionController(Display.DEFAULT_DISPLAY);
  }

  void start() {
    if (!started) {
      started = true;
      heard = false;
      controller.registerCallback(null, this);
      main.postDelayed(askAgain, ASK_AGAIN_MS);
    }
  }

  /** Android has looked at the fingers itself, although they are ours. */
  void again() {
    if (started) {
      Log.i("TalkAccess", "asks for the fingers again");
      controller.unregisterCallback(this);
      controller.registerCallback(null, this);
    }
  }

  void stop() {
    if (started) {
      started = false;
      main.removeCallbacksAndMessages(null);
      touches.reset();
      controller.unregisterCallback(this);
    }
  }

  private void guard(Runnable task) {
    try {
      task.run();
    } catch (RuntimeException e) {
      Errors.save(service, e, "skipped");
      try {
        stop();
      } catch (RuntimeException again) {
        Log.i("TalkAccess", "the fingers cannot be given back: " + again);
      }
    }
  }

  // ---------------------------------------------------------------- from Android

  @Override
  public void onMotionEvent(MotionEvent event) {
    guard(() -> handle(event));
  }

  @Override
  public void onStateChanged(int state) {
    Log.i("TalkAccessTouch", TouchInteractionController.stateToString(state));
    if (state == TouchInteractionController.STATE_CLEAR && touches.isTouched()) {
      touches.reset();
    }
    if (state == TouchInteractionController.STATE_CLEAR && lookedFrom > 0) {
      long from = lookedFrom;
      lookedFrom = 0;
      guard(() -> touches.lookedShortly(
          from, SystemClock.uptimeMillis(), lastX / perCm, lastY / perCm));
    }
  }

  /** Whether the fingers are ours now, and Android does nothing with them. */
  private boolean isOurs() {
    int state = controller.getState();
    return state == TouchInteractionController.STATE_CLEAR
        || state == TouchInteractionController.STATE_TOUCH_INTERACTING;
  }

  private void handle(MotionEvent event) {
    heard = true;
    if (!isOurs()) {
      watchSplitTap(event);
      return;
    }
    if (sliding) {
      slide(event);
      return;
    }
    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
      endDirect();
      direct = false;
      if (!owner.isWriting() && feelOther(event)) {
        owner.onFirstFinger();
        return;
      }
      direct =
          owner.isDirectKey(Math.round(event.getX()), Math.round(event.getY())) && !passNext
              && !owner.isWriting();
      if (direct) {
        measure();
        owner.onFirstFinger();
        touches.reset();
      }
    }
    if (direct) {
      type(event);
      return;
    }
    long time = event.getEventTime();
    int index = event.getActionIndex();
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        measure();
        owner.onFirstFinger();
        touches.reset();
        endStay();
        lookedFrom = 0;
        sliding = false;
        onKeys = false;
        if (owner.isWriting()) {
          down(event, index, time);
          break;
        }
        if (passNext || owner.isDirect(Math.round(event.getX()), Math.round(event.getY()))
            && !isAtEdge(event.getY())) {
          passNext = false;
          controller.requestDelegating();
          break;
        }
        down(event, index, time);
        onKeys = owner.onKey(lastX, lastY);
        if (!onKeys && owner.isOnAppKeys(lastX, lastY)) {
          main.postDelayed(appKeys, APP_KEYS_MS);
        }
        break;
      case MotionEvent.ACTION_POINTER_DOWN:
        onKeys = false;
        main.removeCallbacks(appKeys);
        endStay();
        down(event, index, time);
        break;
      case MotionEvent.ACTION_MOVE:
        if (touches.isOver() && event.getPointerCount() == 1 && feelOther(event)) {
          // A key was held with a double tap, and the finger looks for one of its letters.
          break;
        }
        for (int i = 0; i < event.getPointerCount(); i++) {
          touches.move(event.getPointerId(i), event.getX(i) / perCm, event.getY(i) / perCm);
        }
        touches.moved(time);
        break;
      case MotionEvent.ACTION_POINTER_UP:
      case MotionEvent.ACTION_UP:
        main.removeCallbacks(appKeys);
        touches.up(event.getPointerId(index), time);
        Runnable lifted = onLifted;
        endStay();
        if (lifted != null) {
          lifted.run();
        }
        break;
      case MotionEvent.ACTION_CANCEL:
        touches.cancel();
        endStay();
        break;
      default:
        break;
    }
  }

  private boolean direct;

  /** Where each finger that types has landed, by its number. */
  private final Map<Integer, Point> typing = new HashMap<>();

  private static final long HOLD_KEY_MS = 700;

  /** A finger that stays longer only wants to hear the key. */
  private static final long QUICK_KEY_MS = 350;

  /** When each finger has landed. */
  private final Map<Integer, Long> landedAt = new HashMap<>();

  private final Runnable holdKey = () -> guard(this::holdDirect);

  private void holdDirect() {
    if (typing.size() == 1) {
      Point place = typing.values().iterator().next();
      typing.clear();
      owner.onDirectKey(place.x, place.y, true);
    }
  }

  private void endDirect() {
    typing.clear();
    landedAt.clear();
    main.removeCallbacks(holdKey);
  }

  /** Fingers that type without being told first: each one types where it landed. */
  private void type(MotionEvent event) {
    int index = event.getActionIndex();
    int id = event.getPointerId(index);
    Point place = new Point(Math.round(event.getX(index)), Math.round(event.getY(index)));
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
      case MotionEvent.ACTION_POINTER_DOWN:
        main.removeCallbacks(holdKey);
        typing.put(id, place);
        landedAt.put(id, event.getEventTime());
        owner.onDirectDown(place.x, place.y);
        if (typing.size() == 1) {
          main.postDelayed(holdKey, HOLD_KEY_MS);
        }
        break;
      case MotionEvent.ACTION_POINTER_UP:
      case MotionEvent.ACTION_UP:
        main.removeCallbacks(holdKey);
        Point landed = typing.remove(id);
        Long since = landedAt.remove(id);
        boolean quick = since != null && event.getEventTime() - since <= QUICK_KEY_MS;
        if (!quick) {
          owner.onDirectEnd();
        }
        // A finger that went far away did not mean a key.
        if (landed != null && quick
            && Math.hypot(place.x - landed.x, place.y - landed.y) < 1.2f * perCm) {
          owner.onDirectKey(landed.x, landed.y, false);
        }
        break;
      case MotionEvent.ACTION_MOVE:
        // After a key was held, the finger looks for one of its letters.
        if (typing.isEmpty() && feelOther(event)) {
          direct = false;
        }
        break;
      case MotionEvent.ACTION_CANCEL:
        endDirect();
        break;
      default:
        break;
    }
  }

  /** Says each key that the finger reaches, and types the one where it is lifted. */
  private void slide(MotionEvent event) {
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_MOVE:
        if (!feelOther(event)) {
          owner.onKey(Math.round(event.getX()), Math.round(event.getY()));
        }
        break;
      case MotionEvent.ACTION_UP:
        sliding = false;
        owner.onKeyLeft();
        break;
      case MotionEvent.ACTION_DOWN:
      case MotionEvent.ACTION_CANCEL:
      case MotionEvent.ACTION_POINTER_DOWN:
        // Another finger ends the typing.
        sliding = false;
        owner.onKeysEnd();
        break;
      default:
        break;
    }
  }

  private void startOnAppKeys() {
    if (started && touches.isResting()) {
      onExplore();
    }
  }

  /**
   * The keyboard follows the finger over the other letters of a held key, and types the one where it
   * is lifted. Android tells the keyboard where the finger is.
   */
  private boolean feelOther(MotionEvent event) {
    if (!owner.isOtherKey(Math.round(event.getX()), Math.round(event.getY()))) {
      return false;
    }
    sliding = false;
    owner.onKeysEnd();
    touches.reset();
    if (controller.getState() == TouchInteractionController.STATE_TOUCH_INTERACTING) {
      controller.requestTouchExploration();
    }
    return true;
  }

  /** Whether a finger is on the keys and has not been lifted. */
  boolean isSliding() {
    return started && sliding;
  }

  /** The keyboard feels the finger that stays on the key, and shows the other letters itself. */
  void passKey() {
    if (started && direct && touches(1)
        && controller.getState() == TouchInteractionController.STATE_TOUCH_INTERACTING) {
      direct = false;
      endDirect();
      controller.requestDelegating();
      return;
    }
    if (started && sliding
        && controller.getState() == TouchInteractionController.STATE_TOUCH_INTERACTING) {
      sliding = false;
      touches.reset();
      controller.requestDelegating();
    }
  }

  /** Whether this many fingers type without being told first. */
  private boolean touches(int count) {
    return landedAt.size() == count;
  }

  /** Whether a finger still holds a key that it pressed directly. */
  boolean isHoldingDirect() {
    return started && direct && touches(1);
  }

  private boolean isAtEdge(float y) {
    return y < EDGE_CM * perCm || y > height - EDGE_CM * perCm;
  }

  /**
   * Waits until the finger has stayed for this time. An app that gets it only for a moment takes it
   * for a tap. When the finger was lifted before, the other task does the long press.
   */
  void whenHeld(long time, Runnable stays, Runnable lifted) {
    if (!isHeld()) {
      lifted.run();
      return;
    }
    onLifted = lifted;
    onStay = stays;
    main.postDelayed(stay, Math.max(1, touches.began() + time - SystemClock.uptimeMillis()));
  }

  private Runnable onLifted;
  private Runnable onStay;
  private final Runnable stay =
      () -> {
        Runnable task = onStay;
        endStay();
        if (task != null) {
          task.run();
        }
      };

  private void endStay() {
    main.removeCallbacks(stay);
    onStay = null;
    onLifted = null;
  }

  private boolean isHeld() {
    return started && touches.isTouched()
        && controller.getState() == TouchInteractionController.STATE_TOUCH_INTERACTING;
  }

  /** The next touch goes to the app as it is. */
  void passNext() {
    passNext = true;
  }

  /** The finger is still on the screen after a double tap. From now on the app feels it. */
  void passHold(Rect item) {
    if (isHeld()) {
      touches.reset();
      if (item.contains(lastX, lastY)) {
        // The finger is on the item already, so nothing has to be moved to it.
        controller.requestDelegating();
      } else {
        controller.performLongClickAndStartDrag();
      }
    }
  }

  /**
   * Lets the app feel a short tap as a finger that looks around, which keyboards inside an app wait
   * for. Returns false when Android has finished the touch already.
   */
  boolean passTap() {
    Log.i("TalkAccessTouch", "tap in " + TouchInteractionController.stateToString(controller.getState()));
    if (!started || touches.isTouched()
        || controller.getState() != TouchInteractionController.STATE_TOUCH_INTERACTING) {
      return false;
    }
    controller.requestTouchExploration();
    return true;
  }

  /** While a finger looks around, Android tells only when another one lands and when both move. */
  private void watchSplitTap(MotionEvent event) {
    if (controller.getState() != TouchInteractionController.STATE_TOUCH_EXPLORING) {
      return;
    }
    if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
        && event.getPointerCount() == 2) {
      main.postDelayed(splitTap, SPLIT_TAP_MS);
    } else {
      main.removeCallbacks(splitTap);
    }
  }

  private void endSplitTap() {
    owner.onSplitTap();
  }

  private void down(MotionEvent event, int index, long time) {
    lastX = Math.round(event.getX(index));
    lastY = Math.round(event.getY(index));
    touches.down(
        event.getPointerId(index), event.getX(index) / perCm, event.getY(index) / perCm, time);
  }

  private void measure() {
    DisplayMetrics screen = service.getResources().getDisplayMetrics();
    // Some phones say something impossible about their size.
    boolean right = screen.xdpi > 0.6f * screen.densityDpi && screen.xdpi < 1.7f * screen.densityDpi;
    perCm = (right ? screen.xdpi : screen.densityDpi) / 2.54f;
    Rect all =
        service.getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
    height = all.height();
    touches.setSlow(Settings.get(service).tapPause);
    touches.setWait(200L * Settings.get(service).selectDelay);
    touches.setScreen(all.width() / perCm, all.height() / perCm);
  }

  // ---------------------------------------------------------------- from the touches

  @Override
  public void onGesture(int gesture, float startX) {
    owner.onGesture(gesture, startX);
  }

  @Override
  public void onTap(float x, float y) {
    owner.onTap(Math.round(x * perCm), Math.round(y * perCm));
  }

  @Override
  public boolean isWriting() {
    return owner.isWriting();
  }

  @Override
  public void onLine(List<float[]> line) {
    owner.onLine(line);
  }

  @Override
  public boolean wantsThird() {
    return owner.wantsThird();
  }

  @Override
  public boolean onPinch(boolean apart) {
    return owner.onPinch(apart);
  }

  @Override
  public boolean isInstant(float x, float y) {
    return owner.isInstant(Math.round(x * perCm), Math.round(y * perCm));
  }

  @Override
  public void onExplore() {
    touches.reset();
    if (onKeys) {
      sliding = true;
      return;
    }
    if (isOurs()) {
      lookedFrom = touches.began();
      controller.requestTouchExploration();
    }
  }

  /** When the finger has landed that looks around now, or 0. */
  private long lookedFrom;

  @Override
  public void onDrag(int pointer) {
    touches.reset();
    if (isOurs()) {
      controller.requestDragging(pointer);
    }
  }

  @Override
  public void onPassOn() {
    touches.reset();
    if (isOurs()) {
      controller.requestDelegating();
    }
  }

  @Override
  public void later(long delay) {
    main.postDelayed(check, Math.max(1, delay));
  }

  @Override
  public void buzz() {
    Vibrator vibrator = service.getSystemService(Vibrator.class);
    if (vibrator != null) {
      vibrator.vibrate(
          VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK), Speaker.AUDIO);
    }
  }
}
