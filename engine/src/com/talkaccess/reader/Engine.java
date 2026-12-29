/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.app.Notification;
import android.content.pm.PackageManager;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.Log;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.Date;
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
  private static final long PRESS_ANSWER_MS = 2000;
  private static final long NEW_WINDOW_MS = 250;
  private static final long TYPING_MS = 200;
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
  private String lastNotification = "";
  private long notifiedAt;
  private volatile String app = "";

  /** The app whose window came to the front last. A game may have no items at all. */
  private volatile String front = "";
  private final SecondVoice second;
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
  private long typedAt;
  private long cursorAt;
  private int typingWindow = -1;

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
  private final Runnable tellPlace = () -> guard(this::sayPlace);
  private final Runnable enterWindow = () -> guard(this::enterNewWindow);

  Engine(AccessibilityService service, Speaker speaker, SecondVoice second) {
    this.second = second;
    tables = new Tables(service);
    this.service = service;
    this.speaker = speaker;
    rotor = new Rotor(service, this, speaker);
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

  /** Where the keyboard is. A tap there types at once. */
  private volatile Rect typingArea = new Rect();

  boolean isTyping(int x, int y) {
    return typingWindow >= 0 && typingArea.contains(x, y);
  }

  /** One tap: goes to the item under the finger. On a keyboard it types the letter. */
  interface Consumer {
    void take(Rect place);
  }

  /** Holds the item, or lets the app feel the finger when the item knows no long press. */
  void hold(Consumer passOn) {
    onGesture(
        () -> {
          AccessibilityNodeInfo node = here();
          for (int depth = 0; node != null && depth < 20; depth++) {
            if (offers(node, true)) {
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

  void focusAt(int x, int y) {
    onGesture(
        () -> {
          for (AccessibilityWindowInfo window : service.getWindows()) {
            Rect place = new Rect();
            window.getBoundsInScreen(place);
            AccessibilityNodeInfo root = place.contains(x, y) ? window.getRoot() : null;
            AccessibilityNodeInfo item = root == null ? null : itemAt(root, x, y, 0);
            if (item == null) {
              continue;
            }
            if (window.getId() == typingWindow) {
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

  /** The item that lies on top at this place. */
  private static AccessibilityNodeInfo itemAt(AccessibilityNodeInfo node, int x, int y, int depth) {
    Rect place = new Rect();
    node.getBoundsInScreen(place);
    if (!place.contains(x, y) || !Nodes.isVisible(node) || depth > 60) {
      return null;
    }
    for (int i = node.getChildCount() - 1; i >= 0; i--) {
      AccessibilityNodeInfo child = node.getChild(i);
      AccessibilityNodeInfo item = child == null ? null : itemAt(child, x, y, depth + 1);
      if (item != null) {
        return item;
      }
    }
    return Nodes.isStop(node) ? node : null;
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
      readFromHere();
    } else {
      speaker.say(speaker.last(), true);
    }
  }

  /** Where the item is in its list, and in which app. */
  void sayWhere() {
    AccessibilityNodeInfo item = here();
    String app = item == null ? "" : appName(item.getPackageName());
    String row = item == null ? "" : Nodes.row(service, item);
    String text = row.isEmpty() ? app : row + ", " + app;
    speaker.say(text.isEmpty() ? service.getString(R.string.no_text) : text, true);
  }

  void changeVolume(boolean more) {
    AudioManager audio = (AudioManager) service.getSystemService(AccessibilityService.AUDIO_SERVICE);
    int stream =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? AudioManager.STREAM_ACCESSIBILITY : AudioManager.STREAM_MUSIC;
    audio.adjustStreamVolume(
        stream, more ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
    int percent = 100 * audio.getStreamVolume(stream) / Math.max(1, audio.getStreamMaxVolume(stream));
    speaker.say(service.getString(R.string.percent, percent), true);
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

  private void post(Runnable task) {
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
    switch (event.getEventType()) {
      case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
        changes++;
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

  private void handle(AccessibilityEvent event) {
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
        speaker.play(Sounds.CLICK);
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
        onTyped(event);
        break;
      case AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED:
        onCursor(event);
        break;
      case AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED:
        onNotification(event);
        break;
      case AccessibilityEvent.TYPE_ANNOUNCEMENT:
        speaker.say(join(event), false);
        break;
      default:
        break;
    }
  }

  private static String join(AccessibilityEvent event) {
    StringBuilder text = new StringBuilder();
    for (CharSequence part : event.getText()) {
      String clean = Nodes.clean(part);
      if (!clean.isEmpty()) {
        text.append(text.length() > 0 ? ", " : "").append(clean);
      }
    }
    return text.length() > 0 ? text.toString() : Nodes.clean(event.getContentDescription());
  }

  private void onTouched(AccessibilityNodeInfo touched) {
    AccessibilityNodeInfo item = touched == null ? null : Nodes.stopFor(touched);
    touchedKey = item != null && item.getWindowId() == typingWindow ? item : null;
    if (item == null) {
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
    return Actions.hasOwn(item)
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

  private static int soundOf(String window) {
    return window.contains("Dialog") ? Sounds.DIALOG
        : window.contains("Popup") || window.contains("Menu") ? Sounds.POPUP : Sounds.WINDOW;
  }

  private void onWindow(AccessibilityEvent event) {
    if (isBehind(event.getWindowId())) {
      return;
    }
    String name = String.valueOf(event.getPackageName());
    boolean own = name.equals(service.getPackageName());
    String keyboard =
        String.valueOf(
            android.provider.Settings.Secure.getString(
                service.getContentResolver(),
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD));
    if (event.getWindowId() != typingWindow
        && (!own || String.valueOf(event.getClassName()).startsWith(name))) {
      // Our own menu lies over the app and does not count.
      front = name;
    }
    if (!own && !keyboard.startsWith(name + "/")) {
      Words.get(service).pause(false);
    }
    String title = isPictureOfApp(event) ? "" : join(event);
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessWindow", event.getClassName() + ": " + title);
    }
    long now = SystemClock.uptimeMillis();
    if (!title.isEmpty() && (!title.equals(windowTitle) || now - windowTime > 1500)) {
      windowTitle = title;
      windowTime = now;
      speaker.play(soundOf(String.valueOf(event.getClassName())));
      speaker.say(title, true);
    }
    waits = 0;
    handler.removeCallbacks(enterWindow);
    handler.postDelayed(enterWindow, NEW_WINDOW_MS);
  }

  /** Since Android 12 the system shows the picture of an app while it opens. */
  private static boolean isPictureOfApp(AccessibilityEvent event) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
      return false;
    }
    AccessibilityNodeInfo source = event.getSource();
    if (source == null) {
      // The picture has gone already, or it cannot be reached yet.
      return "android.widget.FrameLayout".contentEquals(String.valueOf(event.getClassName()));
    }
    AccessibilityNodeInfo item = Order.edge(source, true, Nodes::isStop);
    return item != null && isOpening(item) && Nodes.name(item).equals(join(event));
  }

  /** The status bar tells about itself while the user works in an app. */
  private boolean isBehind(int id) {
    for (AccessibilityWindowInfo window : service.getWindows()) {
      if (window.getId() == id) {
        return window.getType() == AccessibilityWindowInfo.TYPE_SYSTEM
            && !window.isActive() && !window.isFocused();
      }
    }
    return false;
  }

  /** Puts the reader on the first item, or on the text box where the user can write. */
  private void enterNewWindow() {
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
      item = Order.edge(root, true, Nodes::isStop);
    }
    if (item == null && waits == 2) {
      forgetScreenSlowly();
    }
    if (waits < 6 && (item == null || isOpening(item))) {
      // The app shows only its picture at first.
      waits++;
      handler.postDelayed(enterWindow, NEW_WINDOW_MS);
      return;
    }
    if (item == null) {
      return;
    }
    if (Nodes.name(item).equals(windowTitle)) {
      // The title was spoken just now.
      show(item);
    } else {
      focus(item, false);
    }
  }

  private static boolean isOpening(AccessibilityNodeInfo item) {
    return !Nodes.isActionable(item) && Order.next(item, true, Nodes::isStop) == null;
  }

  private void onWindows() {
    int keyboard = -1;
    for (AccessibilityWindowInfo window : service.getWindows()) {
      if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        keyboard = window.getId();
        Rect area = new Rect();
        window.getBoundsInScreen(area);
        typingArea = area;
      }
    }
    if ((keyboard < 0) != (typingWindow < 0)) {
      speaker.say(
          service.getString(keyboard < 0 ? R.string.keyboard_off : R.string.keyboard_on), false);
    }
    typingWindow = keyboard;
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
    if (source != null && source.isEditable() && !source.equals(current)) {
      focus(source, true);
    }
  }

  /** Something else moved the reader, for example the app itself. */
  private void onFocusMoved(AccessibilityNodeInfo source) {
    if (source == null || source.equals(current)) {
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

  private boolean isOwn(AccessibilityNodeInfo item) {
    for (AccessibilityNodeInfo known : own) {
      if (item.equals(known)) {
        return true;
      }
    }
    return false;
  }

  private void onTyped(AccessibilityEvent event) {
    typedAt = SystemClock.uptimeMillis();
    CharSequence before = event.getBeforeText();
    CharSequence after = event.getText().isEmpty() ? "" : event.getText().get(0);
    int from = event.getFromIndex();
    int added = event.getAddedCount();
    int removed = event.getRemovedCount();
    if (added > removed && from >= 0 && from + added <= after.length()) {
      if (event.isPassword()) {
        speaker.say(service.getString(R.string.hidden_char), true);
        return;
      }
      // Keyboards replace the whole word at each letter. Only the end of it is new.
      int same = 0;
      while (before != null && same < removed && from + same < before.length()
          && before.charAt(from + same) == after.charAt(from + same)) {
        same++;
      }
      int echo = Settings.get(service).echo;
      String letters = after.subSequence(from + same, from + added).toString();
      String word = echo == Settings.ECHO_LETTERS || letters.length() != 1
          ? "" : wordBefore(after, from + added);
      if (echo == Settings.ECHO_NOTHING) {
        return;
      }
      if (echo != Settings.ECHO_WORDS || letters.length() > 1) {
        speaker.say(rotor.spell(letters), true);
      }
      speaker.say(word, echo == Settings.ECHO_WORDS);
    } else if (removed > added && before != null && from >= 0
        && from + removed <= before.length()) {
      String gone =
          event.isPassword()
              ? service.getString(R.string.hidden_char)
              : rotor.spell(before.subSequence(from + added, from + removed).toString());
      speaker.play(Sounds.DELETE);
      speaker.say(service.getString(R.string.deleted, gone), true);
    }
  }

  /** The word that a space or a mark at the end has just finished, or an empty text. */
  private static String wordBefore(CharSequence text, int end) {
    int last = end - 1;
    if (last < 1 || Character.isLetterOrDigit(text.charAt(last))
        || Character.getType(text.charAt(last)) == Character.NON_SPACING_MARK) {
      return "";
    }
    int first = last;
    while (first > 0 && !Character.isWhitespace(text.charAt(first - 1))) {
      first--;
    }
    return text.subSequence(first, last).toString();
  }

  /** The reader moves the cursor itself and has said the letter already. */
  void expectCursor() {
    cursorAt = SystemClock.uptimeMillis();
  }

  private void onCursor(AccessibilityEvent event) {
    long now = SystemClock.uptimeMillis();
    if (now - typedAt < TYPING_MS || now - cursorAt < 2 * TYPING_MS || event.isPassword()) {
      return;
    }
    int place = event.getFromIndex();
    CharSequence text = event.getText().isEmpty() ? "" : event.getText().get(0);
    if (place == event.getToIndex() && place >= 0 && place < text.length() && current != null
        && current.equals(event.getSource())) {
      speaker.say(rotor.spell(String.valueOf(text.charAt(place))), true);
    }
  }

  private void onNotification(AccessibilityEvent event) {
    String text = join(event);
    if (event.getParcelableData() instanceof Notification) {
      if (text.isEmpty()) {
        text = textOf((Notification) event.getParcelableData());
      }
      long now = SystemClock.uptimeMillis();
      if (text.isEmpty() || text.equals(lastNotification) && now - notifiedAt < 3000) {
        // Apps send a group and its message together.
        return;
      }
      lastNotification = text;
      notifiedAt = now;
      String app = appName(event.getPackageName());
      String time = DateFormat.getTimeFormat(service).format(new Date());
      history.add(app + ": " + text + ", " + time);
      if (!Settings.get(service).notifications) {
        return;
      }
      KeyguardManager lock =
          (KeyguardManager) service.getSystemService(AccessibilityService.KEYGUARD_SERVICE);
      if (lock != null && lock.isKeyguardLocked()) {
        text = service.getString(R.string.locked_notification, app);
      } else {
        text = app + ": " + text;
      }
      speaker.play(Sounds.ALERT);
      second.say(SecondVoice.FOR_NOTIFICATIONS, text, false);
      return;
    }
    speaker.say(text, false);
  }

  /** Newer apps give no text for the event, so it comes from the notification itself. */
  private static String textOf(Notification notification) {
    Bundle extras = notification.extras;
    String title = extras == null ? "" : Nodes.clean(extras.getCharSequence(Notification.EXTRA_TITLE));
    String text = extras == null ? "" : Nodes.clean(extras.getCharSequence(Notification.EXTRA_TEXT));
    return title.isEmpty() || text.isEmpty() ? title + text : title + ", " + text;
  }

  private String appName(CharSequence name) {
    if (name == null) {
      return "";
    }
    PackageManager apps = service.getPackageManager();
    try {
      return String.valueOf(apps.getApplicationLabel(apps.getApplicationInfo(name.toString(), 0)));
    } catch (PackageManager.NameNotFoundException e) {
      return "";
    }
  }

  // ---------------------------------------------------------------- moving

  private AccessibilityNodeInfo root() {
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
  private AccessibilityNodeInfo here() {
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

  private void remember(AccessibilityNodeInfo item) {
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
    rotor.onNewItem();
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
    AccessibilityNodeInfo list = listAround(item);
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

  /** The list, the bar or the page around an item. */
  private static AccessibilityNodeInfo containerOf(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo node = item;
    AccessibilityNodeInfo top = item;
    for (int depth = 0; node != null && depth < 60; depth++) {
      if (!node.equals(item) && (node.isScrollable() || node.getCollectionInfo() != null)) {
        return node;
      }
      top = node;
      node = node.getParent();
    }
    return top;
  }

  /** Goes to the first item of the next or the previous group on the screen. */
  void moveToContainer(AccessibilityNodeInfo item, boolean forward) {
    AccessibilityNodeInfo root = root();
    if (item == null || root == null) {
      first(true);
      return;
    }
    AccessibilityNodeInfo now = containerOf(item);
    AccessibilityNodeInfo found = item;
    AccessibilityNodeInfo next = null;
    for (int i = 0; i < 300 && next == null; i++) {
      found = Order.next(found, forward, Nodes::isStop);
      if (found == null) {
        break;
      }
      if (!containerOf(found).equals(now)) {
        next = found;
      }
    }
    if (next != null && !forward) {
      // Backward comes to the end of the group, but the user wants its beginning.
      AccessibilityNodeInfo group = containerOf(next);
      for (int i = 0; i < 300; i++) {
        AccessibilityNodeInfo before = Order.next(next, false, Nodes::isStop);
        if (before == null || !containerOf(before).equals(group)) {
          break;
        }
        next = before;
      }
    }
    goOrStop(next);
  }

  /** Goes to the nearest item that lies straight above or below. */
  void moveStraight(AccessibilityNodeInfo item, boolean forward) {
    AccessibilityNodeInfo root = root();
    if (item == null || root == null) {
      first(true);
      return;
    }
    Rect from = new Rect();
    Rect place = new Rect();
    item.getBoundsInScreen(from);
    AccessibilityNodeInfo best = null;
    int nearest = Integer.MAX_VALUE;
    AccessibilityNodeInfo other = Order.edge(root, true, Nodes::isStop);
    for (int i = 0; other != null && i < 300; i++) {
      other.getBoundsInScreen(place);
      int away = forward ? place.top - from.bottom : from.top - place.bottom;
      // Neighbours can overlap by a few pixels.
      if (away > -from.height() / 3 && away < nearest && !other.equals(item)
          && place.left < from.right && place.right > from.left) {
        nearest = away;
        best = other;
      }
      other = Order.next(other, true, Nodes::isStop);
    }
    goOrStop(best);
  }

  private void goOrStop(AccessibilityNodeInfo item) {
    if (item == null) {
      speaker.play(Sounds.EDGE);
      speaker.say(service.getString(R.string.not_found), true);
    } else {
      showWhole(item);
      focus(item, true);
    }
  }

  void move(boolean forward) {
    moveTo(Nodes::isStop, forward);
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
    if (passed[0] != null && isEmptyList(passed[0], from)) {
      // Android may have looked at the list before the app has put its rows there.
      forgetScreenSlowly();
      found = Order.next(from, forward, filter);
    }
    // Before the reader leaves a list, the rest of the list comes on the screen.
    AccessibilityNodeInfo list = Nodes.scrollable(from, forward);
    for (int i = 0; list != null && i < 20; i++) {
      if (found != null && Order.isInside(found, list)) {
        break;
      }
      AccessibilityNodeInfo inList = i == 0 ? reveal(list, from, forward, filter) : null;
      if (inList == null) {
        inList = scroll(list, from, forward, filter);
      }
      if (inList != null) {
        found = inList;
        if (isIncomplete(found)) {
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
      // The second swipe at the end starts again at the other end.
      first(forward);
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
    AccessibilityNodeInfo best = null;
    long distance = Long.MAX_VALUE;
    Rect place = new Rect();
    AccessibilityNodeInfo item = Order.edge(root, true, Nodes::isStop);
    for (int i = 0; item != null && i < 200 && gestures.isEmpty(); i++) {
      item.getBoundsInScreen(place);
      // The height counts more, because lists go from the top to the bottom.
      long away = 4L * Math.abs(place.centerY() - currentPlace.centerY())
          + Math.abs(place.centerX() - currentPlace.centerX());
      if (away < distance) {
        distance = away;
        best = item;
      }
      item = Order.next(item, true, Nodes::isStop);
    }
    return best;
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

  private static boolean isIncomplete(AccessibilityNodeInfo item) {
    if (item.getChildCount() == 0) {
      return false;
    }
    AccessibilityNodeInfo list = listAround(item);
    if (list == null || !Nodes.isCut(item, list)) {
      return false;
    }
    for (int i = 0; i < item.getChildCount() && i < 8; i++) {
      AccessibilityNodeInfo child = item.getChild(i);
      if (child != null && !Nodes.isVisible(child) && !Nodes.ownText(child).isEmpty()) {
        return true;
      }
    }
    return Nodes.name(item).isEmpty();
  }

  /** A list on the screen in which the reader finds nothing at all. */
  private static boolean isEmptyList(AccessibilityNodeInfo list, AccessibilityNodeInfo from) {
    return Nodes.isVisible(list) && !list.equals(from) && !Order.isInside(from, list)
        && Order.edge(list, true, Nodes::isStop) == null;
  }

  private static AccessibilityNodeInfo listAround(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo list = item.getParent();
    while (list != null && !list.isScrollable()) {
      list = list.getParent();
    }
    return list;
  }

  /** The texts of a row that is cut at the edge of its list are missing, so it moves first. */
  private void showWhole(AccessibilityNodeInfo item) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !isIncomplete(item)) {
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
    String old = sight(list, forward);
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
        String sight = sight(list, forward);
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

  /** The first row and its place. */
  private static String sight(AccessibilityNodeInfo list, boolean forward) {
    AccessibilityNodeInfo row = Order.edge(list, forward, Nodes::isStop);
    if (row == null) {
      return "";
    }
    Rect place = new Rect();
    row.getBoundsInScreen(place);
    return Nodes.name(row) + place.toShortString();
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
    AccessibilityNodeInfo item = root == null ? null : Order.edge(root, first, Nodes::isStop);
    if (item == null) {
      // Android 5 may remember the screen as it was before the app has filled it.
      forgetScreenSlowly();
      root = root();
      item = root == null ? null : Order.edge(root, first, Nodes::isStop);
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
    boolean sideways = Settings.get(service).movement == Settings.DOWN_IS_NEXT;
    rotor.move(here(), forward, forward == sideways);
  }

  void chooseRotor(int step) {
    speaker.play(Sounds.ROTOR);
    rotor.choose(here(), step);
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
    return box != null && box.isEditable() ? box : null;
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
              root == null ? null : Order.edge(root, true, Nodes::isStop);
          while (item != null && nodes.size() < MOST_ITEMS && gestures.isEmpty()) {
            busySince = SystemClock.uptimeMillis();
            nodes.add(item);
            texts.add(describe(item));
            item = Order.next(item, true, Nodes::isStop);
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
    post(
        () -> {
          AccessibilityNodeInfo box = editor();
          if (box == null) {
            speaker.say(service.getString(R.string.assistant_no_box), true);
            return;
          }
          CharSequence old = box.getText();
          boolean isHint =
              Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && box.isShowingHintText();
          Bundle arguments = new Bundle();
          arguments.putCharSequence(
              AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
              old == null || old.length() == 0 || isHint ? text : old + " " + text);
          boolean done = box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments);
          typedAt = SystemClock.uptimeMillis();
          speaker.play(done ? Sounds.DONE : Sounds.ERROR);
          speaker.say(done ? text : service.getString(R.string.act_failed), true);
        });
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
    String text = itemText();
    Clips clips = Clips.get(service);
    boolean done = append ? clips.append(text) : clips.copy(text);
    speaker.play(done ? Sounds.COPY : Sounds.EDGE);
    speaker.say(
        service.getString(!done ? R.string.no_text : append ? R.string.appended : R.string.copied),
        true);
  }

  /** Some apps only name the action and forget to say that the item can be pressed. */
  private static boolean offers(AccessibilityNodeInfo node, boolean isLong) {
    return (isLong ? node.isLongClickable() : node.isClickable())
        || node.getActionList().contains(
            isLong
                ? AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK
                : AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
  }

  void click(boolean isLong) {
    AccessibilityNodeInfo node = here();
    if (rotor.act(node)) {
      return;
    }
    int action =
        isLong ? AccessibilityNodeInfo.ACTION_LONG_CLICK : AccessibilityNodeInfo.ACTION_CLICK;
    for (int depth = 0; node != null && depth < 20; depth++) {
      if (offers(node, isLong) && node.performAction(action)) {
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
    AccessibilityNodeInfo found = Order.next(from, true, Nodes::isStop);
    AccessibilityNodeInfo list = Nodes.scrollable(from, true);
    if (list != null && (found == null || !Order.isInside(found, list))) {
      AccessibilityNodeInfo inList = scroll(list, from, true, Nodes::isStop);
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
