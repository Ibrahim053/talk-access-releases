/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * Splits one item, such as a long message or a text that is being written, into lines, sentences,
 * words or letters. Swipes to the side then go from piece to piece, and up and down choose the
 * size. A double tap offers what can be done with a piece. Used on the thread of the engine.
 */
final class Pieces {

  private static final int LETTERS = 0;
  private static final int WORDS = 1;
  static final int LINES = 2;
  private static final int SENTENCES = 3;
  private static final int PARAGRAPHS = 4;

  /** At a mark that the user has chosen. */
  static final int CUSTOM = 5;

  private static final int[] NAMES = {
    R.string.rotor_chars, R.string.rotor_words, R.string.rotor_lines, R.string.rotor_sentences,
    R.string.rotor_paragraphs
  };

  private static final int MOST_LETTERS = 20_000;

  private final Context context;
  private final Engine engine;
  private final Speaker speaker;
  private final Rotor rotor;

  /** The item that is split, or null. */
  private AccessibilityNodeInfo item;

  private String text = "";

  /** Where each piece begins and ends: from, to, from, to. */
  private List<int[]> pieces = new ArrayList<>();

  /** The lines as they are on the screen. */
  private List<int[]> lines = new ArrayList<>();

  private int size = LINES;
  private int place;

  /** Where the user has begun to choose a longer part, or -1. */
  private int mark = -1;

  Pieces(Context context, Engine engine, Speaker speaker, Rotor rotor) {
    this.context = context;
    this.engine = engine;
    this.speaker = speaker;
    this.rotor = rotor;
  }

  boolean isOn() {
    return item != null;
  }

  /** The reader goes to an item. Any other one than this one ends it. */
  void onItem(AccessibilityNodeInfo other) {
    if (item != null && !item.equals(other)) {
      item = null;
    }
  }

  /** The gesture begins it, and ends it again. */
  void toggle(AccessibilityNodeInfo wanted) {
    if (item != null) {
      end();
      return;
    }
    if (wanted == null || wanted.isPassword() || !start(wanted, 0)) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.no_text), true);
      return;
    }
    KeyguardManager lock = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
    if (!item.isEditable() && !lock.isKeyguardLocked()) {
      // A window of its own. The app cannot take the reader away from the text there.
      item = null;
      ((ReaderService) context).open(PartsActivity.of(context, text, lines));
      return;
    }
    if (item.isEditable() && item.getTextSelectionEnd() > 0) {
      place = find(item.getTextSelectionEnd());
    }
    speaker.play(Sounds.ON);
    speaker.say(
        context.getString(R.string.pieces_on, context.getString(NAMES[size]), pieces.size())
            + ". " + piece(),
        true);
  }

  void end() {
    item = null;
    speaker.play(Sounds.OFF);
    speaker.say(context.getString(R.string.pieces_off), true);
  }

  private boolean start(AccessibilityNodeInfo wanted, int at) {
    item = wanted;
    mark = -1;
    read();
    if (text.isEmpty()) {
      item = null;
      return false;
    }
    size = LINES;
    split();
    place = find(at);
    return true;
  }

  // ---------------------------------------------------------------- the text and its parts

  private void read() {
    lines = new ArrayList<>();
    if (item.isEditable()) {
      text = Edits.text(item);
      addLines(item, text, 0);
      return;
    }
    StringBuilder all = new StringBuilder();
    collect(item, all, 0);
    text = all.toString();
    String name = Nodes.name(item);
    if (text.trim().length() * 2 < name.length()) {
      // The app gives the text in another way.
      text = name;
      lines = new ArrayList<>();
      addLines(null, text, 0);
    }
  }

  /** A message is often made of several texts: who has written it, the text itself, the time. */
  private void collect(AccessibilityNodeInfo node, StringBuilder all, int depth) {
    CharSequence label = node.getContentDescription();
    CharSequence own = node.getText();
    boolean described = label != null && label.toString().trim().length() > 0;
    String part = described ? label.toString() : own == null ? "" : own.toString();
    if (!part.trim().isEmpty()) {
      if (all.length() > 0) {
        all.append('\n');
      }
      int start = all.length();
      all.append(part);
      addLines(described ? null : node, part, start);
      return;
    }
    for (int i = 0; i < node.getChildCount() && depth < 20; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child != null && !(child.isClickable() && Nodes.isStop(child))) {
        collect(child, all, depth + 1);
      }
    }
  }

  private void addLines(AccessibilityNodeInfo node, String part, int start) {
    int[] rows = node == null ? null : rows(node, part.length());
    int from = 0;
    for (int i = 1; i <= part.length(); i++) {
      boolean ends = i == part.length() || part.charAt(i - 1) == '\n'
          || rows != null && rows[i] >= 0 && rows[i - 1] >= 0 && rows[i] > rows[i - 1];
      if (ends) {
        add(lines, part, from, i, start);
        from = i;
      }
    }
  }

  /** How far down each letter is on the screen, or null when the app does not tell. */
  private static int[] rows(AccessibilityNodeInfo node, int length) {
    String key = AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY;
    if (length == 0 || !node.getAvailableExtraData().contains(key)) {
      return null;
    }
    int asked = Math.min(length, MOST_LETTERS);
    Bundle which = new Bundle();
    which.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, 0);
    which.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, asked);
    // A busy app may miss the first question.
    if (!node.refreshWithExtraData(key, which) && !node.refreshWithExtraData(key, which)) {
      return null;
    }
    Parcelable[] places = node.getExtras().getParcelableArray(key);
    if (places == null) {
      return null;
    }
    int[] rows = new int[length];
    for (int i = 0; i < length; i++) {
      RectF at = i < places.length ? (RectF) places[i] : null;
      rows[i] = at == null ? -1 : Math.round(at.centerY());
    }
    return rows;
  }

  private static void add(List<int[]> list, String text, int from, int to, int offset) {
    while (from < to && Character.isWhitespace(text.charAt(from))) {
      from++;
    }
    while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
      to--;
    }
    if (to > from) {
      list.add(new int[] {offset + from, offset + to});
    }
  }

  private void split() {
    if (size == LINES) {
      pieces = lines;
      return;
    }
    pieces = split(text, size, "");
  }

  static List<int[]> split(String text, int size, String mark) {
    List<int[]> found = new ArrayList<>();
    if (size == CUSTOM) {
      int from = 0;
      while (from < text.length()) {
        int at = end(text, from, mark);
        // The mark stays with the part that it ends.
        add(found, text, from, at, 0);
        from = at;
      }
      return found;
    }
    if (size == SENTENCES) {
      BreakIterator sentences = BreakIterator.getSentenceInstance();
      sentences.setText(text);
      int from = sentences.first();
      for (int to = sentences.next(); to != BreakIterator.DONE; to = sentences.next()) {
        add(found, text, from, to, 0);
        from = to;
      }
      return found;
    }
    if (size == LETTERS) {
      BreakIterator letters = BreakIterator.getCharacterInstance();
      letters.setText(text);
      int from = letters.first();
      for (int to = letters.next(); to != BreakIterator.DONE; to = letters.next()) {
        // A space is a letter too, and it can be deleted.
        found.add(new int[] {from, to});
        from = to;
      }
      return found;
    }
    int from = 0;
    for (int i = 0; i <= text.length(); i++) {
      boolean ends = i == text.length()
          || (size == WORDS ? Character.isWhitespace(text.charAt(i)) : text.charAt(i) == '\n');
      if (ends) {
        add(found, text, from, i, 0);
        from = i + 1;
      }
    }
    return found;
  }

  /** Behind the next mark. The comma and the question mark look different in Arabic. */
  private static int end(String text, int from, String mark) {
    String other = mark.equals(",") ? "\u060c" : mark.equals("\u060c") ? ","
        : mark.equals("?") ? "\u061f" : mark.equals("\u061f") ? "?"
        : mark.equals(";") ? "\u061b" : mark.equals("\u061b") ? ";" : mark;
    int one = text.indexOf(mark, from);
    int two = text.indexOf(other, from);
    int at = one < 0 ? two : two < 0 ? one : Math.min(one, two);
    return at < 0 ? text.length() : at + mark.length();
  }

  /** The piece at this place of the text. */
  private int find(int at) {
    for (int i = 0; i < pieces.size(); i++) {
      if (at < pieces.get(i)[1]) {
        return i;
      }
    }
    return Math.max(0, pieces.size() - 1);
  }

  /** The user can write in between, so the text is read again. */
  private boolean freshen() {
    if (!item.refresh()) {
      item = null;
      return false;
    }
    if (item.isEditable() && !Edits.text(item).equals(text)) {
      int at = pieces.isEmpty() ? 0 : pieces.get(Math.min(place, pieces.size() - 1))[0];
      read();
      split();
      mark = -1;
      place = find(at);
    }
    if (pieces.isEmpty()) {
      end();
      return false;
    }
    place = Math.min(place, pieces.size() - 1);
    return true;
  }

  private String piece() {
    if (pieces.isEmpty()) {
      return "";
    }
    int[] now = pieces.get(place);
    return rotor.spell(text.substring(now[0], now[1]));
  }

  // ---------------------------------------------------------------- moving

  /** Returns false when the item has gone, so that the usual navigation goes on. */
  boolean move(boolean forward) {
    if (!freshen()) {
      return false;
    }
    int next = place + (forward ? 1 : -1);
    if (next < 0 || next >= pieces.size()) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.not_found), true);
      return true;
    }
    place = next;
    say();
    return true;
  }

  private void say() {
    speaker.play(Sounds.TEXT);
    speaker.say(piece(), true);
    if (size == LETTERS && Settings.get(context).phonetic) {
      engine.sayLater(Marks.word(context, piece()));
    }
    if (item.isEditable()) {
      // What the user types now comes at this place.
      int at = pieces.get(place)[0];
      engine.typing().edits.mark(item, at, at);
    }
    if (Log.isLoggable("TalkAccessSpeech", Log.VERBOSE)) {
      Log.v("TalkAccessPieces", size + " " + place + " of " + pieces.size());
    }
  }

  boolean resize(boolean larger) {
    if (!freshen()) {
      return false;
    }
    int at = pieces.get(place)[0];
    size = (size + (larger ? 1 : NAMES.length - 1)) % NAMES.length;
    split();
    if (pieces.isEmpty()) {
      size = LINES;
      split();
    }
    place = find(at);
    speaker.play(Sounds.ROTOR);
    speaker.say(context.getString(NAMES[size]) + ". " + piece(), true);
    return true;
  }

  // ---------------------------------------------------------------- what can be done

  /** What the menu needs. The texts stay as they are while it is open. */
  final class Part {
    final AccessibilityNodeInfo box = item;
    final boolean editable = item.isEditable();
    final String all = text;
    final int from = pieces.get(place)[0];
    final int to = pieces.get(place)[1];
    final int begun = mark;
    final int used = size;

    String text() {
      return all.substring(from, to);
    }

    /** From where the user has begun to the end of this piece. */
    String marked() {
      return all.substring(Math.min(begun, from), Math.max(begun, to));
    }

    void begin() {
      engine.onGesture(
          () -> {
            back();
            mark = from;
            speaker.say(context.getString(R.string.pieces_begun), true);
          });
    }

    /** Goes back to the piece after the menu has closed. */
    void back() {
      AccessibilityNodeInfo known = box;
      if (!known.refresh()) {
        return;
      }
      engine.showAgain(known);
      if (start(known, 0)) {
        size = used;
        split();
        mark = begun;
        place = find(from);
      }
    }

    /** Writes something else over a part of the text. */
    void write(int start, int end, String with, int said) {
      engine.onGesture(
          () -> {
            boolean done =
                box.refresh() && Edits.text(box).equals(all)
                    && engine.typing().edits.replace(box, start, end, with);
            back();
            speaker.play(done ? Sounds.DONE : Sounds.ERROR);
            speaker.say(
                done ? context.getString(said) + ". " + piece()
                    : context.getString(R.string.act_failed),
                true);
          });
    }
  }

  /** The piece where the user is, or null. */
  Part part() {
    return item != null && freshen() ? new Part() : null;
  }
}
