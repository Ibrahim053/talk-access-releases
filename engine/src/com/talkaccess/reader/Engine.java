/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Follows the screen and moves on it. All of it runs on one thread of its own: an app that hangs
 * can make this thread wait, but never the main thread, so Android does not close the reader.
 */
final class Engine {

  private static final int FOCUS = AccessibilityNodeInfo.FOCUS_ACCESSIBILITY;
  private static final long SCROLL_WAIT_MS = 500;
  private static final long SCROLL_END_MS = 120;
  private static final long REVEAL_MS = 250;
  private static final long STILL_MS = 50;

  /** An app that moves the reader itself does it before this time. */
  private static final long LOOK_MS = 600;
  private static final long QUIET_LOOK_MS = 5000;

  private static final long PRESS_ANSWER_MS = 2000;
  private static final long NEW_WINDOW_MS = 150;
  static final long TYPING_MS = 200;
  private static final long OWN_MOVE_MS = 600;
  private static final long LETTER_MS = 900;
  private static final int MOST_ITEMS = 400;
  private static final int MOST_PAGES = 15;

  private final AccessibilityService service;
  private final Speaker speaker;
  private final Rotor rotor;
  private final HandlerThread thread;
  private final Handler handler;

  /** Gestures come before the events that wait. */
  private final Queue<Runnable> gestures = new ConcurrentLinkedQueue<>();

  /** Counts the changes on the screen, to know whether the item must be read again. */
  private volatile int changes;

  private volatile long busySince;
  private volatile boolean reading;

  /** The names of the last items. */
  private final String[] recent = new String[12];

  /** The items that the reader itself went to last. */
  private final AccessibilityNodeInfo[] own = new AccessibilityNodeInfo[8];

  private int recentCount;
  private volatile String app = "";

  /** The app whose window came to the front last. A game may have no items at all. */
  private volatile String front = "";
  final Notices notices;
  private final Tables tables;

  /** The notifications that came. */
  final History history = new History();

  private final Object scrollLock = new Object();
  private int scrolls;

  private AccessibilityNodeInfo current;

  /** Where the item is, to stay at the same place when the app takes the item away. */
  private final Rect currentPlace = new Rect();

  private int currentWindow = -1;

  /** The last item of each window, to come back to it. */
  private final LinkedHashMap<Integer, AccessibilityNodeInfo> lastItems = new LinkedHashMap<>();
  private int currentChanges;
  private String currentState = "";
  private String windowTitle = "";
  private long windowTime;
  private int waits;
  private long movedAt;
  private volatile boolean looking;

  /** Whether the screen is on. */
  private volatile boolean awake = true;

  private volatile boolean keysChanged = true;
  private long keysReadAt;
  private long lookedAt;
  private volatile boolean holdable;
  private volatile boolean inText;
  private final Typing typing;
  final GroupWalk groups;
  final Pieces pieces;
  private final Sleep sleep;

  /** For the lists that the user scrolls with two fingers. */
  private volatile long touchAt;

  private volatile int touches;
  private int touchOfItem;
  private AccessibilityNodeInfo touchedItem;

  private volatile long gestureAt;
  private volatile long ownScrollAt;
  private volatile String place = "";

  private AccessibilityNodeInfo touchedKey;
  private boolean atEdge;
  private String lastLive = "";

  private final Runnable ahead = () -> guard(this::lookAhead);
  private final Runnable backToText = () -> guard(this::takeBack);
  private final Runnable sayTyped = () -> guard(this::sayTyped);
  private final Runnable tellLock = () -> guard(this::sayLock);
  private final Runnable lookForHold = () -> guard(this::lookForHold);
  private final Runnable look = () -> guard(this::lookAfterCurrent);
  private final Runnable readKeys = () -> guard(this::readKeysNow);
  private final Runnable tellPlace = () -> guard(this::sayPlace);
  private final Runnable enterWindow = () -> guard(this::enterNewWindow);

  Engine(AccessibilityService service, Speaker speaker, SecondVoice second) {
    tables = new Tables(service);
    this.service = service;
    this.speaker = speaker;
    rotor = new Rotor(service, this, speaker);
    sleep = new Sleep(service);
    notices = new Notices(service, speaker, second, history, sleep);
    groups = new GroupWalk(service, this, speaker);
    pieces = new Pieces(service, this, speaker, rotor);
    typing = new Typing(service, speaker, rotor);
    thread = new HandlerThread("engine", Process.THREAD_PRIORITY_URGENT_DISPLAY);
    thread.start();
    handler = new Handler(thread.getLooper());
  }

  void close() {
    handler.removeCallbacksAndMessages(null);
    thread.quit();
  }

  // ---------------------------------------------------------------- the thread

  // ---------------------------------------------------------------- for our own touch

  /** Whether the place is on the keyboard of the phone. */
  boolean isTyping(int x, int y) {
    return typing.isOn(x, y);
  }

  interface Consumer {
    void take(Rect place);
  }

  /**
   * After a double tap the finger stays: the app feels it, like on the iPhone. Only a row of a list
   * is held by its own action, because that also works with a finger that leaves early.
   */
  void hold(boolean canPass, Consumer passOn) {
    onGesture(
        () -> {
          AccessibilityNodeInfo node = here();
          if (node != null && typing.isKeyboard(node.getWindowId())) {
            Typing.Key key = typing.at(currentPlace.centerX(), currentPlace.centerY());
            if (key != null) {
              holdKey(key, () -> speaker.play(Sounds.ERROR));
              return;
            }
          }
          Rect link = node == null ? null : Links.placeOfOne(node);
          if (link != null && touch(link, true)) {
            speaker.play(Sounds.HOLD);
            return;
          }
          boolean finger = canPass && node != null && Look.wantsFinger(node);
          for (int depth = 0; !finger && node != null && depth < (canPass ? 6 : 20)
              && !node.isScrollable(); depth++) {
            if (Look.offers(node, true)) {
              click(true);
              return;
            }
            node = node.getParent();
          }
          speaker.stop();
          speaker.play(Sounds.HOLD);
          passOn.take(new Rect(currentPlace));
        });
  }

  /** Counts what the fingers have found, so that a tap that found nothing gets help. */
  int hovers() {
    return hovers;
  }

  private volatile int hovers;
  private String currentName = "";
  private volatile long clickedAt;

  /** One tap: goes to the item under the finger. On a keyboard it types the letter. */
  void focusAt(int x, int y) {
    onGesture(
        () -> {
          for (AccessibilityWindowInfo window : service.getWindows()) {
            Rect place = new Rect();
            window.getBoundsInScreen(place);
            AccessibilityNodeInfo root = place.contains(x, y) ? window.getRoot() : null;
            AccessibilityNodeInfo item = root == null ? null : Look.itemAt(root, x, y, 0);
            if (item == null) {
              continue;
            }
            if (typing.isKeyboard(window.getId())
                && Settings.get(service).keys == Settings.KEYS_LIFT) {
              speaker.say(describe(item), true);
              item.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            } else if (item.equals(current) && isFocused(item)) {
              speaker.say(describe(item), true);
            } else {
              focus(item, true);
            }
            return;
          }
          speaker.play(Sounds.EDGE);
        });
  }

  /** What the last finger has stopped, so that a gesture can tell pausing from going on. */
  private volatile long stoppedAt;

  private volatile boolean stoppedReading;
  private volatile boolean pausedReading;

  private void onFinger() {
    long now = SystemClock.uptimeMillis();
    if (reading || speaker.isSpeaking()) {
      stoppedReading = reading || now - stoppedAt < 300 && stoppedReading;
      stoppedAt = now;
    }
    reading = false;
    awake = true;
    touches++;
    touchAt = now;
    speaker.stop();
  }

  /** Two fingers tap: stops the speech, and the next time it goes on. */
  void pause() {
    if (SystemClock.uptimeMillis() - stoppedAt < 1200) {
      stoppedAt = 0;
      pausedReading = stoppedReading;
      speaker.stop();
    } else if (pausedReading) {
      pausedReading = false;
      reading = speaker.goOn(() -> post(this::readNext));
      if (!reading) {
        readFromHere();
      }
    } else if (!speaker.goOn(null)) {
      speaker.say(speaker.last(), true);
    }
  }

  void sayWhere() {
    AccessibilityNodeInfo item = here();
    Look.sayWhere(
        service, speaker, item, item == null ? "" : notices.appName(item.getPackageName()), typing);
  }

  /** The next page to the side, for example of the home screen. */
  void pageAside(boolean right) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      page(right);
      return;
    }
    AccessibilityNodeInfo.AccessibilityAction side =
        right
            ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
            : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT;
    Nodes.Filter filter = node -> Nodes.isVisible(node) && node.getActionList().contains(side);
    AccessibilityNodeInfo list = here();
    while (list != null && !filter.accepts(list)) {
      list = list.getParent();
    }
    AccessibilityNodeInfo root = list == null ? root() : null;
    if (root != null) {
      list = Order.edge(root, true, filter);
    }
    int before;
    synchronized (scrollLock) {
      before = scrolls;
    }
    ownScrollAt = SystemClock.uptimeMillis();
    if (list == null || !list.performAction(side.getId())) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.not_found), true);
      return;
    }
    speaker.play(Sounds.SCROLL);
    if (!waitForScroll(before)) {
      return;
    }
    // The pages move for a moment, and the old one is still there.
    SystemClock.sleep(250);
    forgetScreenSlowly();
    if (list.refresh()) {
      AccessibilityNodeInfo item = Order.edge(list, true, Nodes::isStop);
      if (item != null) {
        focus(item, true);
      }
    }
  }

  /** Our own touch tells about a finger before Android does. */
  void fingerLanded() {
    onFinger();
  }

  /** The keys of a keyboard move the focus too. */
  void onKey() {
    touchAt = SystemClock.uptimeMillis();
  }

  void stopReading() {
    reading = false;
    speaker.stop();
  }

  void onGesture(Runnable task) {
    reading = false;
    gestureAt = SystemClock.uptimeMillis();
    gestures.add(task);
    handler.postAtFrontOfQueue(() -> guard(null));
  }

  void post(Runnable task) {
    handler.post(() -> guard(task));
  }

  /** An error in one task ends only this task. The reader stays. */
  private void guard(Runnable task) {
    busySince = SystemClock.uptimeMillis();
    try {
      Runnable gesture;
      while ((gesture = gestures.poll()) != null) {
        busySince = SystemClock.uptimeMillis();
        gesture.run();
      }
      if (task != null) {
        task.run();
      }
    } catch (RuntimeException | StackOverflowError e) {
      Errors.save(service, e, "skipped");
    } finally {
      busySince = 0;
      if (app.equals(service.getPackageName())) {
        // Android asks the main thread again for each item that it remembers. In our own screens
        // this thread also draws them, and it can wait for itself for seconds.
        forgetScreenSlowly();
      }
    }
  }

  /** True when an app lets the engine wait for a long time. */
  boolean isStuck() {
    long since = busySince;
    return since != 0 && SystemClock.uptimeMillis() - since > 1200;
  }

  // ---------------------------------------------------------------- events, on the main thread

  void onEvent(AccessibilityEvent event) {
    if (!awake && Sleep.isQuiet(event.getEventType())) {
      // Nobody uses the phone, so this must not cost any battery.
      changes++;
      return;
    }
    switch (event.getEventType()) {
      case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
        changes++;
        keysChanged |= typing.isKeyboard(event.getWindowId());
        lookSoon();
        int types = event.getContentChangeTypes();
        // Most changes are only about the structure. They cost nothing here.
        if (types == AccessibilityEvent.CONTENT_CHANGE_TYPE_UNDEFINED
            || types == AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) {
          return;
        }
        break;
      case AccessibilityEvent.TYPE_VIEW_SCROLLED:
        changes++;
        synchronized (scrollLock) {
          scrolls++;
          scrollLock.notifyAll();
        }
        onScrolled(event);
        return;
      case AccessibilityEvent.TYPE_TOUCH_INTERACTION_START:
        if (SystemClock.uptimeMillis() - touchAt > 60) {
          onFinger();
        }
        return;
      case AccessibilityEvent.TYPE_TOUCH_INTERACTION_END:
        touchAt = SystemClock.uptimeMillis();
        return;
      case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
      case AccessibilityEvent.TYPE_WINDOWS_CHANGED:
        changes++;
        break;
      case AccessibilityEvent.TYPE_VIEW_HOVER_ENTER:
        hovers++;
        break;
      case AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_END:
      case AccessibilityEvent.TYPE_VIEW_CLICKED:
      case AccessibilityEvent.TYPE_VIEW_FOCUSED:
      case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
      case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
      case AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED:
      case AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED:
      case AccessibilityEvent.TYPE_ANNOUNCEMENT:
      case AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY:
        break;
      default:
        return;
    }
    // Android uses the event again after this call.
    AccessibilityEvent copy = AccessibilityEvent.obtain(event);
    post(() -> handle(copy));
  }

  private void sayPlace() {
    speaker.say(place, true);
  }

  /** Says which rows are on the screen after the user moved a list with the fingers. */
  private void onScrolled(AccessibilityEvent event) {
    long now = SystemClock.uptimeMillis();
    int first = event.getFromIndex();
    int last = event.getToIndex();
    int count = event.getItemCount();
    if (now - touchAt > 2000 || now - gestureAt < 1500 || now - ownScrollAt < 1500
        || first < 0 || last < first || last >= count) {
      return;
    }
    place = service.getString(R.string.place, first + 1, last + 1, count);
    handler.removeCallbacks(tellPlace);
    handler.postDelayed(tellPlace, 350);
  }

  // ---------------------------------------------------------------- events, on the engine

  /** The user has locked the phone, or has woken it up. */
  void onScreen(boolean on) {
    awake = on;
    sleep.onScreen(on);
    if (!on) {
      handler.removeCallbacks(look);
      looking = false;
    }
    handler.removeCallbacks(enterWindow);
    handler.removeCallbacks(tellPlace);
    if (on) {
      waits = 0;
      handler.postDelayed(tellLock, 400);
      handler.postDelayed(enterWindow, 500);
    }
  }

  private void sayLock() {
    if (sleep.isWaking() && sleep.tellLock()) {
      speaker.say(service.getString(R.string.lock_screen), false);
    }
  }

  private void handle(AccessibilityEvent event) {
    if (sleep.isUseless(event)) {
      return;
    }
    switch (event.getEventType()) {
      case AccessibilityEvent.TYPE_VIEW_HOVER_ENTER:
        // A swipe that came after this touch has moved the reader already.
        if (event.getEventTime() >= gestureAt) {
          onTouched(event.getSource());
        }
        break;
      case AccessibilityEvent.TYPE_TOUCH_EXPLORATION_GESTURE_END:
        onLifted();
        break;
      case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
        onWindow(event);
        break;
      case AccessibilityEvent.TYPE_WINDOWS_CHANGED:
        onWindows();
        break;
      case AccessibilityEvent.TYPE_VIEW_CLICKED:
        if (!typing.isFrom(event)) {
          speaker.play(Sounds.CLICK);
        }
        handler.postDelayed(() -> guard(this::sayNewState), 120);
        break;
      case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
        onChanged(event);
        break;
      case AccessibilityEvent.TYPE_VIEW_FOCUSED:
        onInputFocus(event.getSource());
        break;
      case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
        onFocusMoved(event.getSource());
        break;
      case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
        typing.onTyped(event);
        handler.removeCallbacks(sayTyped);
        handler.postDelayed(sayTyped, 35);
        break;
      case AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED:
        typing.onCursor(event, current);
        break;
      case AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED:
        notices.onEvent(event, Look.join(event));
        break;
      case AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY:
        if (!event.getText().isEmpty()) {
          rotor.onPassed(
              String.valueOf(event.getText().get(0)), event.getFromIndex(), event.getToIndex());
        }
        break;
      case AccessibilityEvent.TYPE_ANNOUNCEMENT:
        String said = Look.join(event);
        if (!typing.isSpoken(event.getPackageName(), said)) {
          speaker.say(said, false);
        }
        break;
      default:
        break;
    }
  }

  private void onTouched(AccessibilityNodeInfo touched) {
    AccessibilityNodeInfo item = touched == null ? null : Nodes.stopFor(touched);
    boolean onKeys = item != null && typing.isKeyboard(item.getWindowId());
    touchedKey =
        onKeys && Settings.get(service).keys == Settings.KEYS_LIFT ? item : null;
    if (item == null) {
      return;
    }
    if (!onKeys) {
      typing.onItem(item);
    } else if (typing.isPressing()) {
      // No finger is there. The keyboard answers like this when the reader types a key.
      touchedKey = null;
      return;
    }
    // The finger moves over the parts of one item. It is spoken once for each touch.
    boolean again = touches == touchOfItem && item.equals(touchedItem);
    touchOfItem = touches;
    touchedItem = item;
    if (again) {
      return;
    }
    if (item.equals(current) && isFocused(item)) {
      speaker.say(describe(item), true);
    } else {
      focus(item, true);
    }
  }

  private String describe(AccessibilityNodeInfo item) {
    String text = Nodes.describe(service, item);
    return Settings.get(service).sayActions && Actions.hasOwn(item)
        ? text + ", " + service.getString(R.string.has_actions)
        : text;
  }

  private static boolean isFocused(AccessibilityNodeInfo item) {
    return item.isAccessibilityFocused();
  }

  /** On a keyboard, lifting the finger types the letter. */
  private void onLifted() {
    AccessibilityNodeInfo key = touchedKey;
    touchedKey = null;
    if (key != null) {
      key.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }
  }

  private void onWindow(AccessibilityEvent event) {
    if (Look.isBehind(service, event.getWindowId())
        || typing.isMarking() && Look.isSmall(event)) {
      // The small one has only the buttons that Android shows for a selected text.
      return;
    }
    String name = String.valueOf(event.getPackageName());
    boolean own = name.equals(service.getPackageName());
    String keyboard =
        String.valueOf(
            android.provider.Settings.Secure.getString(
                service.getContentResolver(),
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
    if (!typing.isKeyboard(event.getWindowId()) && !keyboard.startsWith(name + "/")
        && (!own || String.valueOf(event.getClassName()).startsWith(name))) {
      // Our own menu lies over the app and does not count.
      front = name;
      ((ReaderService) service).onFront();
    }
    if (!own && !keyboard.startsWith(name + "/")) {
      Words.get(service).pause(false);
    }
    // The lock screen calls itself the notifications. Its name is said by sayLock.
    boolean lock = Sleep.isSystem(event) && sleep.isWaking();
    String title = lock || Look.isPictureOfApp(event) ? "" : Look.join(event);
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessWindow", event.getClassName() + ": " + title);
    }
    long now = SystemClock.uptimeMillis();
    if (!title.isEmpty() && !isReturning() && (!title.equals(windowTitle) || now - windowTime > 1500)) {
      windowTitle = title;
      windowTime = now;
      speaker.play(Look.soundOf(String.valueOf(event.getClassName())));
      speaker.say(title, true);
    }
    waits = 0;
    handler.removeCallbacks(enterWindow);
    handler.postDelayed(enterWindow, NEW_WINDOW_MS);
  }

  /** Puts the reader on the first item, or on the text box where the user can write. */
  private void enterNewWindow() {
    if (sleep.isAsleep()) {
      return;
    }
    if (isReturning()) {
      handler.removeCallbacks(enterWindow);
      handler.postDelayed(enterWindow, 1300);
      return;
    }
    AccessibilityNodeInfo focused = service.findFocus(FOCUS);
    AccessibilityNodeInfo root = root();
    if (root == null || focused != null && focused.getWindowId() == root.getWindowId()) {
      return;
    }
    AccessibilityNodeInfo input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    AccessibilityNodeInfo last = lastItems.get(root.getWindowId());
    AccessibilityNodeInfo item = null;
    if (input != null && input.isEditable()) {
      item = input;
    } else if (last != null && last.refresh() && Nodes.isStop(last)) {
      item = last;
    }
    if (item == null) {
      item = Order.edge(root, true, this::isItem);
    }
    if (item == null) {
      item = Order.edge(root, true, Nodes::isStop);
    }
    if (item == null && waits == 3) {
      forgetScreenSlowly();
    }
    if (waits < 10 && (item == null || Look.isOpening(item))) {
      // The app shows only its picture at first.
      waits++;
      handler.postDelayed(enterWindow, NEW_WINDOW_MS);
      return;
    }
    if (item == null) {
      return;
    }
    if (Nodes.name(item).equals(windowTitle) || sleep.isWaking()) {
      // The title was spoken just now.
      show(item);
    } else {
      focus(item, false);
    }
  }

  private void onWindows() {
    if (typing.lookForKeyboard() && !sleep.isAsleep()) {
      speaker.say(
          service.getString(typing.window() < 0 ? R.string.keyboard_off : R.string.keyboard_on),
          false);
    }
    readKeysSoon(60);
  }

  private void sayTyped() {
    typing.sayTyped();
  }

  private void readKeysNow() {
    if (typing.readKeys()) {
      readKeysSoon(80);
    }
  }

  private void readKeysSoon(long delay) {
    if (typing.window() >= 0) {
      handler.removeCallbacks(readKeys);
      handler.postDelayed(readKeys, delay);
    }
  }

  // ---------------------------------------------------------------- the fingers on the keys

  Typing typing() {
    return typing;
  }

  /** Types the key that the finger has left. */
  void press(Typing.Key key) {
    onGesture(
        () -> {
          typing.press(key);
          // Many keyboards show other letters after this one.
          readKeysSoon(80);
        });
  }

  /** The finger stays on the key: the keyboard shows the other letters. */
  void holdKey(Typing.Key key, Runnable none) {
    onGesture(() -> {
      boolean held = typing.hold(key);
      if (!held) {
        none.run();
      }
      lookForMore(gestureAt, 18, held ? none : null);
    });
  }

  /** Some keyboards say that they hold the key, but only a finger opens its other letters. */
  private void lookForMore(long asked, int times, Runnable none) {
    handler.postDelayed(
        () -> guard(() -> {
          if (gestureAt == asked && !typing.sayMore() && times > 0) {
            if (none != null && times == 15) {
              none.run();
            }
            lookForMore(asked, times - 1, times > 15 ? none : null);
          }
        }),
        250);
  }

  /** Copies, cuts or pastes in the box where the user writes. */
  void edit(int action) {
    typing.edit(editor(), action);
  }

  // ---------------------------------------------------------------- an item that has gone

  /** After a change on the screen. Many come at once, so only one look follows. */
  private void lookSoon() {
    if (!looking) {
      looking = true;
      // Many screens change all the time. While the user only listens, looking less saves battery.
      boolean idle = SystemClock.uptimeMillis() - Math.max(gestureAt, touchAt) > 8000;
      handler.postDelayed(look, idle ? 3 * LOOK_MS : LOOK_MS);
    }
  }

  /**
   * The app took the item of the reader away, for example with a new page in the same window. Like
   * on the iPhone, the reader goes to what is there now and does not wait for the next swipe.
   */
  private void lookAfterCurrent() {
    looking = false;
    typing.checkApp();
    if (keysChanged || SystemClock.uptimeMillis() - keysReadAt > 4000) {
      // All keys are asked for again only when the keyboard has changed.
      keysChanged = false;
      keysReadAt = SystemClock.uptimeMillis();
      readKeysSoon(0);
    }
    if (current == null || reading || sleep.isAsleep() || sleep.isWaking()
        || current.refresh() && Nodes.isVisible(current)) {
      return;
    }
    long now = SystemClock.uptimeMillis();
    if (typing.isBusy() || now - gestureAt < LOOK_MS || now - touchAt < LOOK_MS) {
      // The user is busy. The item is still gone a moment later.
      lookSoon();
      return;
    }
    if (lookedAt > Math.max(gestureAt, touchAt) && now - lookedAt < QUIET_LOOK_MS) {
      // A screen that changes all the time, such as the comments of a live video, must not talk
      // without an end.
      lookSoon();
      return;
    }
    AccessibilityNodeInfo other = service.findFocus(FOCUS);
    if (other != null && !other.equals(current) && other.refresh() && Nodes.isVisible(other)) {
      return;
    }
    AccessibilityNodeInfo item = nearest();
    if (item != null) {
      lookedAt = now;
      Log.i("TalkAccessWindow", "the item has gone");
      focus(item, false);
    }
  }

  private void sayNewState() {
    if (current == null || !current.refresh()) {
      return;
    }
    String state = Nodes.state(service, current);
    String name = Nodes.name(current);
    if (!name.equals(currentName)) {
      currentName = name;
      if (SystemClock.uptimeMillis() - clickedAt < PRESS_ANSWER_MS && !name.isEmpty()) {
        // Many buttons answer with another text on them.
        currentState = state;
        speaker.say(describe(current), true);
        return;
      }
    }
    if (!state.equals(currentState)) {
      currentState = state;
      speaker.say(state, true);
    }
  }

  private void onChanged(AccessibilityEvent event) {
    AccessibilityNodeInfo source = event.getSource();
    if (source == null) {
      return;
    }
    if (source.equals(current)) {
      sayNewState();
    }
    int live = source.getLiveRegion();
    if (live != 0) {
      String text = Nodes.name(source);
      if (!text.isEmpty() && !text.equals(lastLive)) {
        lastLive = text;
        speaker.say(text, live == 2);
      }
    }
  }

  private void onInputFocus(AccessibilityNodeInfo source) {
    // Only text boxes: other views take the input focus without the user.
    if (source != null && source.isEditable() && !source.equals(current) && !isByItself(source)) {
      focus(source, true);
    }
  }

  /** Something else moved the reader, for example the app itself. */
  private void takeBack() {
    if (current != null && current.refresh() && !typing.isKeyboard(current.getWindowId())) {
      movedAt = SystemClock.uptimeMillis();
      current.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
    }
  }

  private void onFocusMoved(AccessibilityNodeInfo source) {
    if (source == null || source.equals(current)) {
      return;
    }
    if (typing.isKeyboard(source.getWindowId())
        && (typing.isPressing() || Settings.get(service).keys != Settings.KEYS_DOUBLE)) {
      // Some keyboards take the reader to the key that was typed. The user is in the text.
      handler.removeCallbacks(backToText);
      handler.postDelayed(backToText, 400);
      return;
    }
    if (isByItself(source)) {
      // Nobody has touched the phone, so the reader stays where the user has left it.
      handler.removeCallbacks(backToText);
      handler.postDelayed(backToText, 100);
      return;
    }
    // During fast swipes the event of an older item comes after the reader has moved on. An item
    // where the reader has not been was chosen by the app, for example after a dialog.
    if (SystemClock.uptimeMillis() - movedAt < OWN_MOVE_MS && isOwn(source)
        || !source.refresh() || !source.isAccessibilityFocused()) {
      return;
    }
    remember(source);
    speaker.say(describe(source) + tables.place(source), true);
    Log.i("TalkAccessWindow", "the app moved the reader");
  }

  /** Whether an app moves the focus in its window, while the user does nothing. */
  private boolean isByItself(AccessibilityNodeInfo source) {
    return SystemClock.uptimeMillis() - Math.max(gestureAt, touchAt) > 3000 && current != null
        && source.getWindowId() == currentWindow && current.refresh() && Nodes.isVisible(current);
  }

  private boolean isOwn(AccessibilityNodeInfo item) {
    for (AccessibilityNodeInfo known : own) {
      if (item.equals(known)) {
        return true;
      }
    }
    return false;
  }

  // ---------------------------------------------------------------- moving

  AccessibilityNodeInfo root() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      return service.getRootInActiveWindow(
          AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID);
    }
    AccessibilityNodeInfo root = service.getRootInActiveWindow();
    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.LOLLIPOP && root != null
        && root.getChildCount() > 0) {
      Nodes.goByPlace = false;
      Nodes.goByPlace = !Nodes.isVisible(root) && !(root.refresh() && Nodes.isVisible(root));
    }
    return root;
  }

  /** The item of the reader as it is now, or null. */
  AccessibilityNodeInfo here() {
    if (current != null && (currentChanges == changes || current.refresh())) {
      currentChanges = changes;
      if (Nodes.isVisible(current)) {
        return current;
      }
    }
    current = service.findFocus(FOCUS);
    currentChanges = changes;
    return current;
  }

  /** The app in which the reader is. */
  String app() {
    return app;
  }

  String front() {
    return front;
  }

  /** Whether the item of the reader can be held, and whether it is a text box. */
  boolean isHoldable() {
    return holdable;
  }

  boolean isInText() {
    return inText;
  }

  /** Three fingers up or down: a page, or what the iPhone opens from the bar with the time. */
  void page(boolean forward, Runnable fromBar) {
    if (Apps.isStatusBar(here())) {
      fromBar.run();
    } else {
      page(forward);
    }
  }

  /** Often the row around the item is what can be held. */
  private void lookForHold() {
    AccessibilityNodeInfo node = current;
    for (int depth = 0; node != null && depth < 8 && !holdable; depth++) {
      holdable = Look.offers(node, true);
      node = node.getParent();
    }
  }

  /** An item for the swipes. What has no name at all is left out, unless the user wants it. */
  boolean isItem(AccessibilityNodeInfo node) {
    return Nodes.isStop(node) && !Names.isSkipped(Settings.get(service), node);
  }

  void select(boolean more) {
    AccessibilityNodeInfo box = here();
    String said = box == null || !box.isEditable() || box.isPassword()
        ? service.getString(R.string.no_text) : typing.edits.grow(box, more);
    speaker.play(said == null ? Sounds.ERROR : Sounds.COPY);
    speaker.say(said == null ? service.getString(R.string.act_failed) : said, true);
  }

  private void remember(AccessibilityNodeInfo item) {
    holdable = item.isLongClickable();
    handler.removeCallbacks(lookForHold);
    if (!holdable) {
      handler.postDelayed(lookForHold, 80);
    }
    inText = item.isEditable();
    app = String.valueOf(item.getPackageName());
    current = item;
    currentChanges = changes;
    currentState = Nodes.state(service, item);
    currentName = Nodes.name(item);
    own[recentCount % own.length] = item;
    recent[recentCount++ % recent.length] = currentName;
    item.getBoundsInScreen(currentPlace);
    currentWindow = item.getWindowId();
    lastItems.remove(currentWindow);
    lastItems.put(currentWindow, item);
    if (lastItems.size() > 8) {
      lastItems.remove(lastItems.keySet().iterator().next());
    }
    atEdge = false;
    pieces.onItem(item);
    rotor.onItem(item, currentName);
  }

  private boolean focus(AccessibilityNodeInfo item, boolean now) {
    // The text comes first. Android needs a moment to move its frame.
    speaker.say(describe(item) + tables.place(item), now);
    speaker.play(Sounds.of(item));
    show(item);
    return true;
  }

  private void show(AccessibilityNodeInfo item) {
    remember(item);
    movedAt = SystemClock.uptimeMillis();
    ownScrollAt = movedAt;
    if (!item.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        && item.refresh()) {
      item.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
    }
    AccessibilityNodeInfo list = Look.listAround(item);
    if (list != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
        && Nodes.isCut(item, list)) {
      item.performAction(
          AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
    }
    handler.removeCallbacks(ahead);
    handler.postDelayed(ahead, 30);
  }

  /** In a web page the browser knows the whole page, also the parts that are not on the screen. */
  void moveTo(String element, Nodes.Filter kind, boolean forward) {
    AccessibilityNodeInfo from = here();
    int action =
        forward
            ? AccessibilityNodeInfo.ACTION_NEXT_HTML_ELEMENT
            : AccessibilityNodeInfo.ACTION_PREVIOUS_HTML_ELEMENT;
    if (from == null || !Nodes.isWeb(from) || (from.getActions() & action) == 0) {
      moveTo(kind, forward);
      return;
    }
    Bundle arguments = new Bundle();
    arguments.putString(AccessibilityNodeInfo.ACTION_ARGUMENT_HTML_ELEMENT_STRING, element);
    movedAt = SystemClock.uptimeMillis();
    ownScrollAt = movedAt;
    if (from.performAction(action, arguments)) {
      for (int i = 0; i < 25; i++) {
        AccessibilityNodeInfo found = service.findFocus(FOCUS);
        if (found != null && !found.equals(from)) {
          movedAt = SystemClock.uptimeMillis();
          speaker.say(describe(found) + tables.place(found), true);
          speaker.play(Sounds.of(found));
          remember(found);
          return;
        }
        SystemClock.sleep(20);
      }
    }
    speaker.play(Sounds.EDGE);
    speaker.say(service.getString(R.string.not_found), true);
  }

  void moveInTable(AccessibilityNodeInfo from, boolean byRows, boolean forward) {
    AccessibilityNodeInfo cell = Tables.beside(from, byRows, forward);
    if (cell == null) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.not_found), true);
      return;
    }
    if (!Nodes.isVisible(cell) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      ownScrollAt = SystemClock.uptimeMillis();
      cell.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
      SystemClock.sleep(150);
      forgetScreen();
      cell.refresh();
    }
    // The text of a cell can be a link in it. An empty cell is also a place.
    AccessibilityNodeInfo inside = Order.edge(cell, true, Nodes::isStop);
    AccessibilityNodeInfo item = inside == null ? cell : inside;
    String text =
        inside == null && Nodes.name(cell).isEmpty()
            ? service.getString(R.string.empty) : describe(item);
    speaker.say(text + tables.place(item), true);
    speaker.play(Sounds.of(item));
    show(item);
  }

  /**
   * Whether the screen has something for this setting of the rotor. Like on the iPhone, the rotor
   * leaves out what is not there.
   */
  boolean isHere(Rotor.Setting setting, AccessibilityNodeInfo item) {
    Nodes.Filter filter = setting.filter();
    if (filter == null || item != null && Nodes.isWeb(item)) {
      return true;
    }
    AccessibilityNodeInfo root = root();
    return root == null
        || Order.edge(root, true, node -> Nodes.isStop(node) && filter.accepts(node)) != null;
  }

  /** Goes to the next group on the screen, or to the item straight above or below. */
  void moveOver(AccessibilityNodeInfo item, boolean byGroups, boolean forward) {
    AccessibilityNodeInfo root = root();
    if (item == null || root == null) {
      first(true);
      return;
    }
    goOrStop(byGroups ? Groups.next(item, forward, this::isItem) : Groups.straight(root, item, forward));
  }

  /** Begins to go through the parts of one item, or ends it. */
  void splitItem() {
    pieces.toggle(textBox());
  }

  private volatile long returnsAt = -10_000;

  /** Our own menu closes, and what comes next is said by the one who has opened it. */
  void expectReturn() {
    returnsAt = SystemClock.uptimeMillis();
  }

  private boolean isReturning() {
    return SystemClock.uptimeMillis() - returnsAt < 1200;
  }

  /** Goes back to the item without a word. */
  void showAgain(AccessibilityNodeInfo item) {
    show(item);
  }

  void goOrStop(AccessibilityNodeInfo item) {
    if (item == null) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.not_found), true);
    } else {
      showWhole(item);
      focus(item, true);
    }
  }

  void move(boolean forward) {
    if (pieces.isOn() && pieces.move(forward)) {
      return;
    }
    if (rotor.isSelecting()) {
      rotor.extend(textBox(), forward);
      return;
    }
    if (rotor.chooseBetter(forward)) {
      return;
    }
    if (groups.move(forward)) {
      return;
    }
    moveTo(this::isItem, forward);
  }

  void moveTo(Nodes.Filter kind, boolean forward) {
    AccessibilityNodeInfo[] passed = new AccessibilityNodeInfo[1];
    Nodes.Filter filter =
        node -> {
          if (node.getCollectionInfo() != null) {
            passed[0] = node;
          }
          return Nodes.isStop(node) && kind.accepts(node);
        };
    AccessibilityNodeInfo from = here();
    if (from == null) {
      AccessibilityNodeInfo near = nearest();
      if (near == null) {
        first(true);
      } else {
        focus(near, true);
      }
      return;
    }
    String text = Nodes.name(from);
    AccessibilityNodeInfo found = Order.next(from, forward, filter);
    if (passed[0] != null && Look.isEmptyList(passed[0], from)) {
      // Android may have looked at the list before the app has put its rows there.
      forgetScreenSlowly();
      found = Order.next(from, forward, filter);
    }
    // Before the reader leaves a list, the rest of the list comes on the screen.
    AccessibilityNodeInfo list = Nodes.scrollable(from, forward);
    Look.Way way = new Look.Way();
    long began = touchAt;
    for (int i = 0; list != null && i < 20; i++) {
      if (found != null && Order.isInside(found, list)) {
        break;
      }
      if (touchAt != began) {
        return;
      }
      if (!way.goesOn(list, forward)) {
        break;
      }
      AccessibilityNodeInfo inList = i == 0 ? reveal(list, from, forward, filter) : null;
      if (inList == null) {
        inList = scroll(list, from, forward, filter);
      }
      if (inList != null) {
        found = inList;
        if (Look.isIncomplete(found)) {
          // The row at the edge can be the old one, which lost some of its texts there.
          showWhole(found);
          AccessibilityNodeInfo after =
              Nodes.name(found).equals(text) ? Order.next(found, forward, filter) : null;
          found = after == null ? found : after;
        }
        break;
      }
      if (!list.refresh() || Nodes.scrollable(list, forward) == null) {
        break;
      }
      if (!Nodes.scrollable(list, forward).equals(list)) {
        list = Nodes.scrollable(list, forward);
      }
    }
    if (found == null && !atEdge) {
      // A list may have got its rows after Android has looked at it.
      forgetScreenSlowly();
      found = Order.next(from, forward, filter);
      AccessibilityNodeInfo root =
          found == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.O ? root() : null;
      if (root != null) {
        found = Order.nextFromTop(root, from, forward, filter);
        Log.i("TalkAccessSpeed", "order: from the top " + (found != null));
      }
    }
    if (found != null) {
      showWhole(found);
      focus(found, true);
      return;
    }
    speaker.play(Sounds.EDGE);
    if (atEdge) {
      // Only when the user wants it, the second swipe at the end starts again at the other end.
      if (Settings.get(service).wrap || Log.isLoggable("TalkAccessWrap", Log.VERBOSE)) {
        first(forward);
      }
      return;
    }
    atEdge = true;
    speaker.say(service.getString(R.string.not_found), true);
  }

  /** The item at the place of the one that is gone, for example after a message was deleted. */
  private AccessibilityNodeInfo nearest() {
    AccessibilityNodeInfo root = root();
    if (root == null || root.getWindowId() != currentWindow || currentPlace.isEmpty()) {
      return null;
    }
    return Order.nearest(root, currentPlace, gestures::isEmpty);
  }

  /** Gets the neighbours of the item from the app now, so that the next swipe does not wait. */
  private void lookAhead() {
    AccessibilityNodeInfo from = current;
    if (from == null || !gestures.isEmpty()) {
      return;
    }
    // It ends at once when the user swipes.
    Order.next(from, true, node -> !gestures.isEmpty() || Nodes.isStop(node));
    Order.next(from, false, node -> !gestures.isEmpty() || Nodes.isStop(node));
  }

  /** Returns false when the reader closes. */
  private boolean waitForScroll(int before) {
    long end = SystemClock.uptimeMillis() + SCROLL_WAIT_MS;
    synchronized (scrollLock) {
      while (scrolls == before) {
        long left = end - SystemClock.uptimeMillis();
        if (left <= 0) {
          break;
        }
        try {
          scrollLock.wait(left);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return false;
        }
      }
    }
    // The first event comes when the list starts to move.
    SystemClock.sleep(60);
    return true;
  }

  /** The texts of a row that is cut at the edge of its list are missing, so it moves first. */
  private void showWhole(AccessibilityNodeInfo item) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !Look.isIncomplete(item)) {
      return;
    }
    int before;
    synchronized (scrollLock) {
      before = scrolls;
    }
    if (item.performAction(
        AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId())) {
      // The app has moved the list already when it answers.
      if (!forgetScreen()) {
        waitForScroll(before);
      }
      item.refresh();
    }
  }

  /** Forgets what Android remembers about the screen. Older phones do it with the next event. */
  private boolean forgetScreen() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && service.clearCache();
  }

  /**
   * Also works before Android 13, where setting the same options again empties the memory. It is
   * slower, so it is only for the moment before the reader says that there is nothing more.
   */
  private void forgetScreenSlowly() {
    if (forgetScreen()) {
      return;
    }
    synchronized (service) {
      AccessibilityServiceInfo info = service.getServiceInfo();
      if (info != null) {
        service.setServiceInfo(info);
      }
    }
  }

  /**
   * Many lists have rows ready below the screen. Such a row comes at once, without the slow
   * movement of a whole page.
   */
  private AccessibilityNodeInfo reveal(
      AccessibilityNodeInfo list, AccessibilityNodeInfo from, boolean forward,
      Nodes.Filter filter) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
      return null;
    }
    AccessibilityNodeInfo hidden = Order.next(from, forward, node -> !Nodes.isVisible(node));
    if (hidden == null || !Order.isInside(hidden, list)) {
      return null;
    }
    Rect row = new Rect();
    Rect screen = new Rect();
    hidden.getBoundsInScreen(row);
    list.getBoundsInScreen(screen);
    if (row.height() >= screen.height()) {
      return null;
    }
    long start = SystemClock.uptimeMillis();
    ownScrollAt = start;
    int before;
    synchronized (scrollLock) {
      before = scrolls;
    }
    if (!hidden.performAction(
        AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId())) {
      return null;
    }
    speaker.play(Sounds.SCROLL);
    boolean fresh = forgetScreen();
    while (SystemClock.uptimeMillis() - start < REVEAL_MS) {
      if (!fresh) {
        if (!waitForNextScroll(before)) {
          return null;
        }
        synchronized (scrollLock) {
          fresh = scrolls != before;
        }
        if (!fresh && hidden.refresh() && Nodes.isVisible(hidden)) {
          // Android tells about the movement only after 100 ms, but the row is there.
          forgetScreenSlowly();
          fresh = true;
        }
      }
      if (fresh) {
        AccessibilityNodeInfo found = Order.next(from, forward, filter);
        if (found != null && Order.isInside(found, list)) {
          Log.i("TalkAccessSpeed", "scroll: row, all " + (SystemClock.uptimeMillis() - start));
          return found;
        }
        SystemClock.sleep(10);
        fresh = forgetScreen();
      }
    }
    return null;
  }

  private AccessibilityNodeInfo scroll(
      AccessibilityNodeInfo list, AccessibilityNodeInfo from, boolean forward,
      Nodes.Filter filter) {
    String text = Nodes.name(from);
    ownScrollAt = SystemClock.uptimeMillis();
    int before;
    synchronized (scrollLock) {
      before = scrolls;
    }
    if (!list.performAction(
        forward
            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
      return null;
    }
    speaker.play(Sounds.SCROLL);
    // The next row comes in at the beginning of the movement, so there is no need to wait for its
    // end. The old row is still there then, which also makes sure that no row is left out.
    long start = SystemClock.uptimeMillis();
    int seen = before;
    long moved = start;
    String old = Look.sight(list, forward);
    String last = old;
    long still = start;
    while (waitForNextScroll(seen)) {
      long now = SystemClock.uptimeMillis();
      // The app answers. A long list is not an app that hangs.
      busySince = now;
      synchronized (scrollLock) {
        if (scrolls != seen) {
          seen = scrolls;
          moved = now;
        }
      }
      boolean ended = seen != before ? now - moved > SCROLL_END_MS : now - start > SCROLL_WAIT_MS;
      if (!list.refresh()) {
        return null;
      }
      // Before the event, an older Android still shows the rows from before the movement.
      boolean fresh = forgetScreen() || seen != before || ended;
      AccessibilityNodeInfo found =
          fresh ? nextInList(list, from, text, forward, filter, ended) : null;
      if (found == null && fresh && !ended) {
        // A new page that does not move any more is ready, also when Android has not said so.
        String sight = Look.sight(list, forward);
        now = SystemClock.uptimeMillis();
        if (!sight.equals(last)) {
          last = sight;
          still = now;
        } else if (!sight.isEmpty() && !sight.equals(old) && now - still >= STILL_MS) {
          ended = true;
          found = nextInList(list, from, text, forward, filter, true);
        }
      }
      if (found != null || ended) {
        Log.i("TalkAccessSpeed", "scroll: start " + (start - ownScrollAt) + ", first "
            + (seen == before ? -1 : moved - start) + ", all "
            + (SystemClock.uptimeMillis() - ownScrollAt) + (found == null ? ", nothing" : ""));
        return found;
      }
    }
    return null;
  }

  private AccessibilityNodeInfo nextInList(
      AccessibilityNodeInfo list, AccessibilityNodeInfo from, String text, boolean forward,
      Nodes.Filter filter, boolean ended) {
    // Lists use the same view again for another row, so the text tells whether it is the same item.
    AccessibilityNodeInfo same = null;
    if (from.refresh() && Nodes.isVisible(from) && Nodes.name(from).equals(text)) {
      same = from;
    } else if (!text.isEmpty()) {
      same = Order.edge(list, !forward, node -> Nodes.isStop(node)
          && Nodes.name(node).equals(text));
    }
    if (same == null && !ended) {
      return null;
    }
    if (same == null) {
      same = lastKnown(list, forward);
    }
    AccessibilityNodeInfo found =
        same == null ? Order.edge(list, forward, filter) : Order.next(same, forward, filter);
    if (found == null || !Order.isInside(found, list)) {
      return null;
    }
    // Android may still remember the row that this view showed before the movement.
    return found.refresh() && filter.accepts(found) ? found : null;
  }

  /** The last of the rows at the beginning that the user has heard already. */
  private AccessibilityNodeInfo lastKnown(AccessibilityNodeInfo list, boolean forward) {
    AccessibilityNodeInfo known = null;
    AccessibilityNodeInfo item = Order.edge(list, forward, Nodes::isStop);
    for (int i = 0; item != null && i < recent.length && Order.isInside(item, list); i++) {
      if (!isRecent(Nodes.name(item))) {
        break;
      }
      known = item;
      item = Order.next(item, forward, Nodes::isStop);
    }
    return known;
  }

  /** A row that is cut at the edge has lost the end of its text. */
  private boolean isRecent(String name) {
    for (String old : recent) {
      if (old != null && !name.isEmpty() && old.startsWith(name)) {
        return true;
      }
    }
    return false;
  }

  /** Waits a moment, or until the list moves. Returns false when the reader closes. */
  private boolean waitForNextScroll(int seen) {
    synchronized (scrollLock) {
      if (scrolls == seen) {
        try {
          scrollLock.wait(20);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return false;
        }
      }
    }
    return true;
  }

  void first(boolean first) {
    AccessibilityNodeInfo root = root();
    AccessibilityNodeInfo item = root == null ? null : Order.edge(root, first, this::isItem);
    if (item == null) {
      // Android 5 may remember the screen as it was before the app has filled it.
      forgetScreenSlowly();
      root = root();
      item = root == null ? null : Order.edge(root, first, this::isItem);
    }
    if (item == null && root != null) {
      item = Order.edge(root, first, Nodes::isStop);
    }
    if (item == null) {
      Log.i("TalkAccessWindow", "nothing here: " + (root == null ? "no window"
          : root.getPackageName() + ", " + root.getChildCount() + ", " + root.isVisibleToUser())
          + ", windows " + service.getWindows().size());
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.no_text), true);
    } else {
      focus(item, true);
    }
  }

  void rotor(boolean forward) {
    // A swipe up means more. With the movement up and down, a swipe to the right does.
    if (pieces.isOn() && pieces.resize(forward)) {
      return;
    }
    boolean sideways = Settings.get(service).movement == Settings.DOWN_IS_NEXT;
    rotor.move(textBox(), forward, forward == sideways);
  }

  /**
   * The item for the rotor. While the user looks for a key on the keyboard, the rotor works on the
   * text that he writes.
   */
  private AccessibilityNodeInfo textBox() {
    AccessibilityNodeInfo item = here();
    if (item != null && typing.isKeyboard(item.getWindowId())) {
      AccessibilityNodeInfo box = editor();
      return box == null ? item : box;
    }
    return item;
  }

  /** Goes to the next thing of this kind, whatever the rotor stands on. For a keyboard. */
  void jump(Rotor.Setting kind, boolean forward) {
    rotor.use(kind, here(), forward, forward);
  }

  /** Takes back the last change of the text, or does it again. */
  void undo(boolean back) {
    AccessibilityNodeInfo box = editor();
    String said =
        box == null ? service.getString(R.string.assistant_no_box) : typing.edits.undo(box, back);
    speaker.play(said == null || box == null ? Sounds.ERROR : Sounds.DONE);
    speaker.say(said == null ? service.getString(R.string.act_failed) : said, true);
  }

  void chooseRotor(int step) {
    speaker.play(Sounds.ROTOR);
    rotor.choose(textBox(), step);
  }

  void slide(AccessibilityNodeInfo item, boolean more) {
    String before = Nodes.state(service, item);
    if (!Actions.slide(item, more)) {
      speaker.play(Sounds.EDGE);
      speaker.say(before, true);
      return;
    }
    // The app tells the new value a moment later, and onChanged says it.
    handler.postDelayed(() -> guard(this::sayNewState), 100);
  }

  void page(boolean forward) {
    page(here(), forward);
  }

  /** Moves the list by one page and goes to its first item. */
  void page(AccessibilityNodeInfo from, boolean forward) {
    AccessibilityNodeInfo list = from == null ? null : Nodes.scrollable(from, forward);
    AccessibilityNodeInfo root = list == null ? root() : null;
    if (root != null) {
      list = Order.edge(root, true,
          node -> Nodes.isVisible(node) && node.equals(Nodes.scrollable(node, forward)));
    }
    int before;
    synchronized (scrollLock) {
      before = scrolls;
    }
    ownScrollAt = SystemClock.uptimeMillis();
    if (list == null || !list.performAction(
        forward
            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.not_found), true);
      return;
    }
    speaker.play(Sounds.SCROLL);
    if (!waitForScroll(before) || !list.refresh()) {
      return;
    }
    // A row that is cut at the top would move the list back.
    AccessibilityNodeInfo top = list;
    AccessibilityNodeInfo item =
        Order.edge(list, true, node -> Nodes.isStop(node) && !Nodes.isCut(node, top));
    if (item == null) {
      item = Order.edge(list, true, Nodes::isStop);
    }
    if (item != null) {
      focus(item, true);
    }
  }

  /** Says it only when the user stays here for a moment. */
  void sayLater(String text) {
    long gesture = gestureAt;
    int touch = touches;
    if (text.isEmpty()) {
      return;
    }
    handler.postDelayed(
        () -> {
          if (gesture == gestureAt && touch == touches) {
            speaker.say(text, false);
          }
        },
        LETTER_MS);
  }

  void sayRate() {
    speaker.say(
        service.getString(R.string.rate_now, Settings.get(service).rate), true);
  }

  /** The box in which the user writes now, or null. */
  AccessibilityNodeInfo editor() {
    AccessibilityNodeInfo root = root();
    AccessibilityNodeInfo box =
        root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    if (box != null && box.isEditable()) {
      return box;
    }
    // The user is on a box, but he has not pressed it yet.
    AccessibilityNodeInfo item = here();
    return item != null && item.isEditable() ? item : null;
  }

  interface Items {
    void onItems(List<AccessibilityNodeInfo> nodes, List<String> texts);
  }

  /** All items of the screen in their order. The answer comes on the thread of the engine. */
  void collect(Items answer) {
    post(
        () -> {
          forgetScreenSlowly();
          List<AccessibilityNodeInfo> nodes = new ArrayList<>();
          List<String> texts = new ArrayList<>();
          AccessibilityNodeInfo root = root();
          AccessibilityNodeInfo item =
              root == null ? null : Order.edge(root, true, this::isItem);
          while (item != null && nodes.size() < MOST_ITEMS && gestures.isEmpty()) {
            busySince = SystemClock.uptimeMillis();
            nodes.add(item);
            texts.add(describe(item));
            item = Order.next(item, true, this::isItem);
          }
          answer.onItems(nodes, texts);
        });
  }

  /** The text of the item, without what the reader adds. Empty for a password. */
  String itemText() {
    AccessibilityNodeInfo item = here();
    return item == null || item.isPassword() ? "" : Nodes.name(item);
  }

  /** Under which the user's name for the item is kept, or an empty text. */
  String itemKey() {
    AccessibilityNodeInfo item = here();
    return item == null || item.isEditable() ? "" : Labels.key(item, Nodes.givenName(item));
  }

  /** The place of the item on the screen, or null. */
  Rect itemPlace() {
    AccessibilityNodeInfo item = here();
    if (item == null) {
      return null;
    }
    Rect place = new Rect();
    item.getBoundsInScreen(place);
    return place;
  }

  void touch(Rect place) {
    post(
        () -> {
          if (!touch(place, false)) {
            speaker.play(Sounds.EDGE);
          }
        });
  }

  /** Writes at the end of the box where the user is writing. */
  void type(String text) {
    post(() -> typing.append(editor(), text));
  }

  /** Looks for an item by a part of its name, also further down in the list. */
  void search(String wanted, boolean press, Runnable notFound) {
    post(
        () -> {
          forgetScreenSlowly();
          for (int page = 0; page <= MOST_PAGES && gestures.isEmpty(); page++) {
            busySince = SystemClock.uptimeMillis();
            AccessibilityNodeInfo root = root();
            AccessibilityNodeInfo found = root == null ? null : named(root, wanted);
            if (found != null) {
              showWhole(found);
              focus(found, true);
              if (press) {
                click(false);
              }
              return;
            }
            AccessibilityNodeInfo list =
                root == null ? null
                    : Order.edge(root, true, node -> Nodes.isVisible(node)
                        && node.equals(Nodes.scrollable(node, true)));
            int before;
            synchronized (scrollLock) {
              before = scrolls;
            }
            ownScrollAt = SystemClock.uptimeMillis();
            if (list == null
                || !list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
              break;
            }
            speaker.play(Sounds.SCROLL);
            if (!waitForScroll(before)) {
              return;
            }
            // The movement of a page must end, or a row is pressed that is not there any more.
            SystemClock.sleep(300);
            forgetScreenSlowly();
          }
          notFound.run();
        });
  }

  /** An item with this name, or else one that has it in its name. */
  private AccessibilityNodeInfo named(AccessibilityNodeInfo root, String wanted) {
    AccessibilityNodeInfo close = null;
    AccessibilityNodeInfo item = Order.edge(root, true, Nodes::isStop);
    for (int i = 0; item != null && i < MOST_ITEMS; i++) {
      String name = Menu.simple(Nodes.name(item));
      if (name.startsWith(wanted)) {
        return item;
      }
      if (close == null && name.contains(wanted)) {
        close = item;
      }
      item = Order.next(item, true, Nodes::isStop);
    }
    return close;
  }

  void goTo(AccessibilityNodeInfo item) {
    post(
        () -> {
          if (item.refresh() && Nodes.isStop(item)) {
            focus(item, true);
          } else {
            speaker.play(Sounds.EDGE);
            speaker.say(service.getString(R.string.item_gone), true);
          }
        });
  }

  void copy(boolean append) {
    AccessibilityNodeInfo box = editor();
    if (!append && Typing.isSelected(box)) {
      edit(AccessibilityNodeInfo.ACTION_COPY);
      return;
    }
    String text = itemText();
    Clips clips = Clips.get(service);
    boolean done = append ? clips.append(text) : clips.copy(text);
    speaker.play(done ? Sounds.COPY : Sounds.EDGE);
    speaker.say(
        service.getString(!done ? R.string.no_text : append ? R.string.appended : R.string.copied),
        true);
  }

  void click(boolean isLong) {
    AccessibilityNodeInfo node = here();
    if (rotor.act(textBox())) {
      return;
    }
    Pieces.Part part = pieces.isOn() ? pieces.part() : null;
    if (part != null) {
      ((ReaderService) service).showPart(part);
      return;
    }
    if (!isLong && node != null && node.isEditable() && node.isFocused() && typing.window() >= 0
        && !Edits.text(node).isEmpty() && !typing.isKeyboard(node.getWindowId())) {
      // The keyboard is there already, so this is for the cursor.
      String place = typing.edits.jump(node);
      if (place != null) {
        speaker.play(Sounds.CLICK);
        speaker.say(place, true);
        return;
      }
    }
    if (!isLong && Links.open(service, node, this::touch)) {
      return;
    }
    int action =
        isLong ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
    for (int depth = 0; node != null && depth < 20; depth++) {
      typing.expectClick();
      if (Look.offers(node, isLong) && node.performAction(action)) {
        clickedAt = SystemClock.uptimeMillis();
        if (isLong) {
          speaker.play(Sounds.HOLD);
        }
        return;
      }
      node = node.getParent();
    }
    // Games and some web pages know only a finger.
    if (current == null || !touch(current, isLong)) {
      speaker.play(Sounds.EDGE);
    }
  }

  /** Touches the middle of the item like a finger. */
  private boolean touch(AccessibilityNodeInfo item, boolean isLong) {
    Rect place = new Rect();
    item.getBoundsInScreen(place);
    return touch(place, isLong);
  }

  private boolean touch(Rect place, boolean isLong) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || place.isEmpty() || place.centerX() < 0 || place.centerY() < 0) {
      return false;
    }
    Path finger = new Path();
    finger.moveTo(place.centerX(), place.centerY());
    long length = isLong ? ViewConfiguration.getLongPressTimeout() + 200L : 50;
    return service.dispatchGesture(
        new GestureDescription.Builder()
            .addStroke(new GestureDescription.StrokeDescription(finger, 0, length))
            .build(),
        null,
        null);
  }

  // ---------------------------------------------------------------- reading on

  void readAll() {
    first(true);
    readFromHere();
  }

  void readFromHere() {
    AccessibilityNodeInfo item = here();
    if (item == null) {
      AccessibilityNodeInfo root = root();
      item = root == null ? null : Order.edge(root, true, Nodes::isStop);
    }
    if (item != null) {
      reading = true;
      read(item, true);
    }
  }

  private void read(AccessibilityNodeInfo item, boolean now) {
    show(item);
    String text = describe(item);
    speaker.say(text, now, () -> post(this::readNext));
  }

  private void readNext() {
    AccessibilityNodeInfo from = reading ? here() : null;
    if (from == null) {
      reading = false;
      return;
    }
    AccessibilityNodeInfo found = Order.next(from, true, this::isItem);
    AccessibilityNodeInfo list = Nodes.scrollable(from, true);
    if (list != null && (found == null || !Order.isInside(found, list))) {
      AccessibilityNodeInfo inList = scroll(list, from, true, this::isItem);
      found = inList == null ? found : inList;
    }
    if (found == null) {
      reading = false;
      speaker.play(Sounds.EDGE);
    } else {
      read(found, false);
    }
  }
}
