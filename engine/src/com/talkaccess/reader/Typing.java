/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Typing with the fingers, and what is spoken while the text changes. The keys of the keyboard are
 * known before a finger comes, so a key is spoken at the moment when the finger touches it.
 */
final class Typing {

  static final class Key {
    final Rect place = new Rect();
    final AccessibilityNodeInfo node;
    final String name;

    /** One of the other letters of a held key. They lie over the usual keys. */
    boolean onTop;

    private Key(AccessibilityNodeInfo node, boolean onTop) {
      this.node = node;
      this.onTop = onTop;
      name = Nodes.name(node);
      node.getBoundsInScreen(place);
    }
  }

  /** How long the letter in the text belongs to the key that was spoken. */
  private static final long KEY_MS = 900;

  private static final int MOST_KEYS = 150;

  private final AccessibilityService service;
  private final Speaker speaker;
  private final Rotor rotor;

  /** Where the keyboard is. */
  private volatile Rect area = new Rect();

  /** Also the places of the small windows above the keys. */
  private volatile List<Rect> areas = new ArrayList<>();

  private volatile int window = -1;
  private volatile List<Key> keys = new ArrayList<>();

  /** How often only a part of the keys was there. */
  private int partial;

  /** A keyboard that an app draws in its own window. */
  private volatile AccessibilityNodeInfo inApp;

  private volatile Rect appArea = new Rect();

  /** True after the keyboard of the app has typed when a finger was lifted. */
  private volatile boolean liftTypes;

  private volatile long spokenAt;
  private volatile String spoken = "";
  private volatile long pressedAt;

  /** How many keys were typed whose letters have not come into the text yet. */
  private int pressed;

  private volatile long clickedAt;
  private long typedAt;

  /** The app of the keyboard, and its windows. Some have small ones above the keys. */
  private volatile String keyboard = "";

  private volatile List<Integer> windows = new ArrayList<>();

  /** The text before the changes that were not spoken yet, or null. */
  private String textBefore;

  private String textNow = "";
  private boolean hidden;
  private long cursorAt;
  final Edits edits;

  /** The reader writes the text itself, so its letters are not spoken. */
  private volatile long ownTextAt;

  Typing(AccessibilityService service, Speaker speaker, Rotor rotor) {
    this.service = service;
    this.speaker = speaker;
    this.rotor = rotor;
    edits = new Edits(service, this);
  }

  void expectOwnText() {
    ownTextAt = SystemClock.uptimeMillis();
    typedAt = ownTextAt;
  }

  // ---------------------------------------------------------------- the keyboard of the phone

  int window() {
    return window;
  }

  /** Whether the window belongs to the keyboard. */
  boolean isKeyboard(int id) {
    return windows.contains(id);
  }

  /** Finds the keyboard. Returns whether it has come or gone. */
  boolean lookForKeyboard() {
    List<Integer> found = new ArrayList<>();
    List<Rect> places = new ArrayList<>();
    Rect largest = new Rect();
    int id = -1;
    for (AccessibilityWindowInfo one : service.getWindows()) {
      if (one.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
        continue;
      }
      found.add(one.getId());
      Rect place = new Rect();
      one.getBoundsInScreen(place);
      places.add(place);
      if (id < 0 || (long) place.width() * place.height()
          > (long) largest.width() * largest.height()) {
        largest = place;
        id = one.getId();
      }
    }
    boolean was = window >= 0;
    windows = found;
    area = largest;
    areas = places;
    if (id != window) {
      keys = new ArrayList<>();
    }
    window = id;
    return was != (id >= 0);
  }

  boolean isOn(int x, int y) {
    if (window < 0) {
      return false;
    }
    for (Rect place : areas) {
      if (place.contains(x, y)) {
        return true;
      }
    }
    return area.contains(x, y);
  }

  /**
   * Reads the keys again. Runs on the thread of the engine. Returns true when the keyboard is just
   * building itself, so that the known keys stay for a moment and it must be read once more.
   */
  boolean readKeys() {
    int id = window;
    if (id < 0) {
      return false;
    }
    List<Key> found = new ArrayList<>();
    boolean read = false;
    for (AccessibilityWindowInfo one : service.getWindows()) {
      AccessibilityNodeInfo root = windows.contains(one.getId()) ? one.getRoot() : null;
      if (root == null) {
        continue;
      }
      if (one.getId() == id) {
        keyboard = String.valueOf(root.getPackageName());
        read = true;
      }
      AccessibilityNodeInfo node = Order.edge(root, true, Nodes::isStop);
      while (node != null && found.size() < MOST_KEYS) {
        Key key = new Key(node, one.getId() != id);
        key.onTop |= others.contains(key.name);
        if (!key.name.isEmpty() && !key.place.isEmpty()) {
          found.add(key);
        }
        node = Order.next(node, true, Nodes::isStop);
      }
    }
    if (!read) {
      return false;
    }
    if (found.size() * 10 < keys.size() * 7 && partial < 3) {
      partial++;
      return true;
    }
    partial = 0;
    if (id == window) {
      keys = found;
      boolean open = false;
      for (Key key : found) {
        open |= key.onTop;
      }
      if (!open) {
        others = new HashSet<>();
      }
      if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
        StringBuilder all = new StringBuilder();
        for (Key key : found) {
          if (key.name.length() == 1) {
            all.append(key.name).append(key.place.centerX()).append(',')
                .append(key.place.centerY()).append(' ');
          }
        }
        Log.v("TalkAccessKeys", all.toString());
      }
    }
    return false;
  }

  /** The key under the finger or close to it, or null. */
  Key at(int x, int y) {
    Key best = null;
    long nearest = Long.MAX_VALUE;
    for (Key key : keys) {
      if (key.onTop && key.place.contains(x, y)) {
        return key;
      }
      long aside = Math.max(0, Math.max(key.place.left - x, x - key.place.right));
      long above = Math.max(0, Math.max(key.place.top - y, y - key.place.bottom));
      long away = aside * aside + above * above;
      if (away < nearest && Math.max(aside, above) * 3 <= key.place.height()) {
        nearest = away;
        best = key;
      }
    }
    return best;
  }

  void say(Key key) {
    speaker.say(key.name, true);
    spokenBy(key.name);
  }

  /** The finger knows this key, although it is not spoken yet. */
  void expect(Key key) {
    spokenBy(key.name);
  }

  private void spokenBy(String name) {
    spoken = name;
    spokenAt = SystemClock.uptimeMillis();
  }

  /** The key with the same name that is closest to where it was. */
  private Key named(Key old) {
    Key best = null;
    for (Key key : keys) {
      if (key.name.equalsIgnoreCase(old.name)
          && (best == null || away(key, old) < away(best, old))) {
        best = key;
      }
    }
    return best;
  }

  private static int away(Key one, Key other) {
    return Math.abs(one.place.centerX() - other.place.centerX())
        + Math.abs(one.place.centerY() - other.place.centerY());
  }

  /** Whether one of the other letters of a held key is at this place. Only a finger types them. */
  boolean isOther(int x, int y) {
    if (others.isEmpty()) {
      return false;
    }
    Key key = at(x, y);
    return key != null && key.onTop;
  }

  /** Types the key. Runs on the thread of the engine. */
  void press(Key key) {
    if (SystemClock.uptimeMillis() - pressedAt > 3 * KEY_MS) {
      pressed = 0;
    }
    pressed++;
    pressedAt = SystemClock.uptimeMillis();
    spokenAt = SystemClock.uptimeMillis();
    Key now = key;
    if (!key.node.refresh() || !Nodes.name(key.node).equalsIgnoreCase(key.name)) {
      // The keyboard has built its keys again, or it has other letters now.
      partial = 3;
      readKeys();
      now = named(key);
      if (now == null) {
        // What the finger has heard is not there any more. Another letter would be a wrong one.
        Key other = at(key.place.centerX(), key.place.centerY());
        if (other != null) {
          say(other);
        }
      }
    }
    boolean done = now != null && now.node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    others = new HashSet<>();
    speaker.play(done ? Sounds.KEY : Sounds.ERROR);
  }

  /** The names of the other letters that the keyboard shows for a held key. */
  private volatile Set<String> others = new HashSet<>();

  /** The names of the keys before one was held. */
  private final List<String> before = new ArrayList<>();

  /** When the keyboard has told something last. */
  private volatile long toldAt;

  private volatile long heldAt;

  /** When a keyboard got the finger itself, because it did not answer. */
  private volatile long givenAt;

  /** A keyboard that has shown its letters without a finger. It may only need some time. */
  private String answers = "";

  /** Whether the letters are coming, so that the keyboard does not need the finger. */
  boolean answersHold() {
    return toldAt > heldAt || answers.equals(keyboard);
  }

  void onGiven() {
    givenAt = SystemClock.uptimeMillis();
  }

  /** Holds the key. Returns false when the keyboard knows this only from a finger. */
  boolean hold(Key key) {
    heldAt = SystemClock.uptimeMillis();
    before.clear();
    for (Key known : keys) {
      before.add(known.name);
    }
    if (!key.node.refresh()
        || !key.node.getActionList()
            .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK)
        || !key.node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
      return false;
    }
    speaker.play(Sounds.HOLD);
    return true;
  }

  /**
   * Says the other letters as soon as the keyboard shows them. Returns false when they are not there
   * yet. Some keyboards need seconds for it.
   */
  boolean sayMore() {
    lookForKeyboard();
    partial = 3;
    readKeys();
    StringBuilder more = new StringBuilder();
    Set<String> found = new HashSet<>();
    for (Key key : keys) {
      if (!before.contains(key.name)) {
        key.onTop = true;
        found.add(key.name);
        more.append(more.length() > 0 ? ", " : "").append(key.name);
      }
    }
    if (more.length() == 0) {
      return false;
    }
    others = found;
    if (givenAt < heldAt) {
      answers = keyboard;
    }
    speaker.say(service.getString(R.string.more_letters, more), true);
    return true;
  }

  /** Whether the keyboard tells about a key that was pressed. */
  boolean isFrom(AccessibilityEvent event) {
    return !keyboard.isEmpty() && keyboard.contentEquals(String.valueOf(event.getPackageName()));
  }

  // ---------------------------------------------------------------- a keyboard inside an app

  /** Whether the finger is on a keyboard of the app that types when the finger is lifted. */
  boolean isOnApp(int x, int y) {
    return inApp != null && liftTypes && appArea.contains(x, y);
  }

  /** The finger has found an item in an app. Runs on the thread of the engine. */
  void onItem(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo parent = item.getParent();
    if (parent == null || !parent.equals(inApp)) {
      inApp = null;
      if (parent == null || parent.getChildCount() < 20) {
        return;
      }
      int letters = 0;
      for (int i = 0; i < parent.getChildCount(); i++) {
        AccessibilityNodeInfo child = parent.getChild(i);
        if (child != null && child.getActionList().contains(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            && Nodes.name(child).length() <= 2) {
          letters++;
        }
      }
      if (letters < 15) {
        return;
      }
      Rect place = new Rect();
      parent.getBoundsInScreen(place);
      appArea = place;
      liftTypes = false;
      inApp = parent;
    }
    spokenBy(Nodes.name(item));
  }

  /** The user presses the item with a double tap, so lifting the finger did not type. */
  void expectClick() {
    clickedAt = SystemClock.uptimeMillis();
  }

  /** The reader has just typed a key of the keyboard. */
  boolean isPressing() {
    return SystemClock.uptimeMillis() - pressedAt < 2 * KEY_MS;
  }

  /** Whether there is a keyboard of an app that must be looked at after a change. */
  boolean hasApp() {
    return inApp != null;
  }

  /** Forgets the keyboard of the app when it has gone. Runs on the thread of the engine. */
  void checkApp() {
    AccessibilityNodeInfo known = inApp;
    if (known == null) {
      return;
    }
    if (!known.refresh() || !Nodes.isVisible(known) || known.getChildCount() < 20) {
      inApp = null;
      return;
    }
    Rect place = new Rect();
    known.getBoundsInScreen(place);
    appArea = place;
  }

  // ---------------------------------------------------------------- what is spoken

  /** The app says the letter that the finger has just heard. */
  boolean isSpoken(CharSequence app, String text) {
    if (keyboard.contentEquals(String.valueOf(app))) {
      toldAt = SystemClock.uptimeMillis();
    }
    if (isPressing() && keyboard.contentEquals(String.valueOf(app))) {
      // Some keyboards say each letter themselves.
      return true;
    }
    return text.equals(spoken) && SystemClock.uptimeMillis() - spokenAt < 2 * KEY_MS;
  }

  /** Keeps the change. The keyboard may need several for one letter, so it is spoken later. */
  void onTyped(AccessibilityEvent event) {
    typedAt = SystemClock.uptimeMillis();
    if (inApp != null && typedAt - spokenAt < KEY_MS) {
      liftTypes = typedAt - clickedAt > KEY_MS;
    }
    CharSequence given = event.getBeforeText();
    String before = given == null ? "" : given.toString();
    if (textBefore == null) {
      textBefore = before;
    }
    textNow = event.getText().isEmpty() ? "" : String.valueOf(event.getText().get(0));
    if (event.getAddedCount() == 0 && event.getRemovedCount() > 0
        && event.getRemovedCount() == before.length()) {
      // The box is empty now. Android gives its hint for the text.
      textNow = "";
    }
    hidden = event.isPassword();
    if (!hidden) {
      edits.onChange(before, textNow, typedAt);
    }
  }

  /** Says what is new since the last time, however many steps the keyboard took for it. */
  void sayTyped() {
    String old = textBefore;
    String now = textNow;
    textBefore = null;
    if (old == null || old.equals(now) || typedAt - ownTextAt < KEY_MS) {
      return;
    }
    int start = 0;
    int shorter = Math.min(old.length(), now.length());
    while (start < shorter && old.charAt(start) == now.charAt(start)) {
      start++;
    }
    int same = 0;
    while (same < shorter - start
        && old.charAt(old.length() - 1 - same) == now.charAt(now.length() - 1 - same)) {
      same++;
    }
    if (hidden) {
      start = shorter;
      same = 0;
    }
    int end = now.length() - same;
    if (end <= start) {
      String gone = old.substring(start, old.length() - same);
      speaker.play(Sounds.DELETE);
      speaker.say(
          service.getString(
              R.string.deleted, hidden ? service.getString(R.string.hidden_char) : rotor.spell(gone)),
          true);
      return;
    }
    // The finger has heard the name of the key already. Saying it again would only hold up.
    // A busy app writes some letters late.
    int length = end - start;
    boolean heard = typedAt - spokenAt < KEY_MS && length == 1
        || typedAt - pressedAt < 3 * KEY_MS
            && (length <= pressed || now.substring(start, end).trim().equalsIgnoreCase(spoken));
    heard &= Settings.get(service).keys != Settings.KEYS_DOUBLE;
    pressed = Math.max(0, pressed - length);
    if (hidden) {
      if (!heard) {
        speaker.say(service.getString(R.string.hidden_char), true);
      }
      return;
    }
    int echo = Settings.get(service).echo;
    if (echo == Settings.ECHO_NOTHING) {
      return;
    }
    if (end - start > 1 && start + same < old.length()) {
      // The keyboard has corrected the word.
      while (start > 0 && !Character.isWhitespace(now.charAt(start - 1))) {
        start--;
      }
    }
    String letters = now.substring(start, end);
    // With words only, a letter is never spoken, also when several come late together. A whole word
    // that no finger has typed, like a correction or a pasted text, is spoken.
    boolean byKeys = typedAt - pressedAt < 3 * KEY_MS && !letters.trim().contains(" ");
    // While the finger types, it hears each key itself. What the keyboard does with the letters
    // meanwhile is not worth a word, except when it puts another word there.
    boolean corrected = end - start > 1 && start + same < old.length();
    if (byKeys && Settings.get(service).keys != Settings.KEYS_DOUBLE && !corrected) {
      heard = true;
    }
    String word =
        echo == Settings.ECHO_LETTERS || letters.length() != 1 && !heard && !byKeys ? "" : wordBefore(now, end);
    boolean says = echo != Settings.ECHO_WORDS || letters.length() > 1 && !byKeys;
    if (says && !heard) {
      speaker.say(rotor.spell(letters), true);
    }
    speaker.say(word, !says);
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

  /** The reader has written something itself. */
  void expectText() {
    typedAt = SystemClock.uptimeMillis();
  }

  /** The reader moves the cursor itself and has said the letter already. */
  void expectCursor() {
    cursorAt = SystemClock.uptimeMillis();
  }

  /** The reader selects a text now. Android shows a small window with its own buttons for it. */
  boolean isMarking() {
    return SystemClock.uptimeMillis() - cursorAt < 1500;
  }

  boolean isBusy() {
    return SystemClock.uptimeMillis() - typedAt < 2 * KEY_MS;
  }

  void onCursor(AccessibilityEvent event, AccessibilityNodeInfo current) {
    long now = SystemClock.uptimeMillis();
    if (now - typedAt < 2 * KEY_MS || isPressing() || now - cursorAt < 2 * Engine.TYPING_MS
        || event.isPassword()) {
      return;
    }
    int place = event.getFromIndex();
    CharSequence text = event.getText().isEmpty() ? "" : event.getText().get(0);
    if (place == event.getToIndex() && place >= 0 && place < text.length() && current != null
        && current.equals(event.getSource())) {
      speaker.say(rotor.spell(String.valueOf(text.charAt(place))), true);
    }
  }

  // ---------------------------------------------------------------- copy, cut and paste

  /** Writes at the end of the box. */
  void append(AccessibilityNodeInfo box, String text) {
    if (box == null) {
      speaker.say(service.getString(R.string.assistant_no_box), true);
      return;
    }
    String old = Edits.text(box);
    boolean done =
        edits.replace(box, old.length(), old.length(), old.isEmpty() ? text : " " + text);
    speaker.play(done ? Sounds.DONE : Sounds.ERROR);
    speaker.say(done ? text : service.getString(R.string.act_failed), true);
  }

  /**
   * Writes a letter that was drawn at the cursor.
   *
   * @param instead whether the letter before the cursor goes away first
   */
  void draw(AccessibilityNodeInfo box, String letter, boolean instead) {
    String text = Edits.text(box);
    int one = Math.max(0, Math.min(box.getTextSelectionStart(), text.length()));
    int two = Math.max(0, Math.min(box.getTextSelectionEnd(), text.length()));
    int start = Math.min(one, two);
    int end = Math.max(one, two);
    String gone = "";
    if (instead && start == end) {
      if (start == 0) {
        speaker.play(Sounds.EDGE);
        return;
      }
      start = text.offsetByCodePoints(start, -1);
    }
    gone = text.substring(start, end);
    if (!edits.replace(box, start, end, letter)) {
      speaker.play(Sounds.ERROR);
      speaker.say(service.getString(R.string.act_failed), true);
      return;
    }
    speaker.play(letter.isEmpty() ? Sounds.DELETE : Sounds.KEY);
    speaker.say(
        letter.isEmpty()
            ? service.getString(R.string.deleted, rotor.spell(gone)) : rotor.spell(letter),
        true);
  }

  /** Copies or cuts what is selected in the box, or puts the last copied text into it. */
  void edit(AccessibilityNodeInfo box, int action) {
    if (box == null) {
      answer(false, R.string.assistant_no_box);
      return;
    }
    if (action == AccessibilityNodeInfo.ACTION_PASTE) {
      boolean done = box.performAction(action) || edits.insertCopied(box);
      expectText();
      answer(done, done ? R.string.pasted : R.string.act_failed);
      return;
    }
    if (!isSelected(box)) {
      // Nothing is selected, so the whole text is meant.
      CharSequence text = box.getText();
      boolean hint =
          android.os.Build.VERSION.SDK_INT >= 26 && box.isShowingHintText();
      if (text == null || text.length() == 0 || hint) {
        answer(false, R.string.no_text);
        return;
      }
      Bundle all = new Bundle();
      all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
      all.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length());
      expectCursor();
      box.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all);
      box.refresh();
    }
    boolean done = !box.isPassword() && box.performAction(action);
    expectText();
    boolean cut = action == AccessibilityNodeInfo.ACTION_CUT;
    answer(done, !done ? R.string.act_failed : cut ? R.string.cut_done : R.string.copied);
  }

  /** Selects the whole text, or nothing any more. */
  void select(AccessibilityNodeInfo box, boolean all) {
    CharSequence text = box == null || !box.isEditable() ? null : box.getText();
    if (text == null || text.length() == 0 || box.isShowingHintText()) {
      answer(false, R.string.no_text);
      return;
    }
    int start = all ? 0 : text.length();
    Bundle place = new Bundle();
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length());
    expectCursor();
    box.refresh();
    // Android calls it a failure when the selection is like that already.
    boolean done =
        box.getTextSelectionStart() == start && box.getTextSelectionEnd() == text.length()
            || box.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, place);
    speaker.say(
        service.getString(
            !done ? R.string.act_failed : all ? R.string.all_selected : R.string.none_selected),
        true);
  }

  static boolean isSelected(AccessibilityNodeInfo box) {
    return box != null && box.getTextSelectionStart() >= 0
        && box.getTextSelectionStart() != box.getTextSelectionEnd();
  }

  private void answer(boolean done, int text) {
    speaker.play(done ? Sounds.COPY : Sounds.ERROR);
    speaker.say(service.getString(text), true);
  }
}
