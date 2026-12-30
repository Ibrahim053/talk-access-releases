/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import java.text.BreakIterator;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * What can be done with a text while it is written: selecting parts of it, writing over them, and
 * taking changes back. Used on the thread of the engine.
 */
final class Edits {

  private static final int MOST = 60;
  private static final int LONGEST = 20_000;
  private static final long ONE_CHANGE_MS = 1500;

  private final Context context;
  private final Typing typing;

  /** The texts before the last changes, and the ones that were taken back. */
  private final Deque<String> before = new ArrayDeque<>();

  private final Deque<String> after = new ArrayDeque<>();
  private String now;

  /** What the reader has just written itself, which is no new change. */
  private String own;

  private long changedAt;
  private boolean adding;

  Edits(Context context, Typing typing) {
    this.context = context;
    this.typing = typing;
  }

  /** The text of the box, or an empty one when it only shows a hint. */
  static String text(AccessibilityNodeInfo box) {
    CharSequence text = box == null || box.isShowingHintText() ? null : box.getText();
    return text == null ? "" : text.toString();
  }

  // ---------------------------------------------------------------- taking back

  void onChange(String old, String text, long time) {
    if (text.equals(own)) {
      own = null;
      now = text;
      return;
    }
    own = null;
    if (old.equals(text)) {
      return;
    }
    if (!old.equals(now)) {
      // Another box.
      before.clear();
    }
    after.clear();
    boolean adds = text.length() == old.length() + 1 && text.startsWith(old);
    boolean goesOn = adds && adding && time - changedAt < ONE_CHANGE_MS
        && !Character.isWhitespace(text.charAt(text.length() - 1));
    if (!goesOn && old.length() <= LONGEST) {
      before.push(old);
      if (before.size() > MOST) {
        before.removeLast();
      }
    }
    adding = adds;
    changedAt = time;
    now = text;
  }

  boolean canUndo(AccessibilityNodeInfo box) {
    return !before.isEmpty() && text(box).equals(now);
  }

  boolean canRedo(AccessibilityNodeInfo box) {
    return !after.isEmpty() && text(box).equals(now);
  }

  /** Returns what to say, or null when it failed. */
  String undo(AccessibilityNodeInfo box, boolean back) {
    if (box == null || !(back ? canUndo(box) : canRedo(box))) {
      return context.getString(back ? R.string.undo_none : R.string.redo_none);
    }
    String old = now;
    String wanted = (back ? before : after).pop();
    int same = 0;
    while (same < Math.min(old.length(), wanted.length())
        && old.charAt(old.length() - 1 - same) == wanted.charAt(wanted.length() - 1 - same)) {
      same++;
    }
    if (!write(box, wanted, wanted.length() - same)) {
      (back ? before : after).push(wanted);
      return null;
    }
    (back ? after : before).push(old);
    adding = false;
    return context.getString(back ? R.string.undone : R.string.redone);
  }

  /** Puts another text into the box, and the cursor to this place. */
  private boolean write(AccessibilityNodeInfo box, String text, int cursor) {
    Bundle arguments = new Bundle();
    arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
    typing.expectOwnText();
    own = text;
    if (!box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
      own = null;
      return false;
    }
    now = text;
    box.refresh();
    if (!text.isEmpty()) {
      mark(box, cursor, cursor);
    }
    return true;
  }

  /** Writes over a part of the text. The user can take it back. */
  boolean replace(AccessibilityNodeInfo box, int start, int end, String with) {
    String text = text(box);
    if (start < 0 || end < start || end > text.length()) {
      return false;
    }
    String wanted = text.substring(0, start) + with + text.substring(end);
    if (!write(box, wanted, start + with.length())) {
      return false;
    }
    before.push(text);
    after.clear();
    adding = false;
    return true;
  }

  /** Deletes what is selected, or the whole text. */
  String delete(AccessibilityNodeInfo box) {
    String text = text(box);
    if (text.isEmpty()) {
      return context.getString(R.string.no_text);
    }
    boolean part = Typing.isSelected(box);
    int start = part ? Math.min(box.getTextSelectionStart(), box.getTextSelectionEnd()) : 0;
    int end =
        part ? Math.max(box.getTextSelectionStart(), box.getTextSelectionEnd()) : text.length();
    return replace(box, start, Math.min(end, text.length()), "")
        ? context.getString(part ? R.string.deleted_selected : R.string.deleted_all) : null;
  }

  // ---------------------------------------------------------------- selecting

  boolean mark(AccessibilityNodeInfo box, int start, int end) {
    if (box.getTextSelectionStart() == start && box.getTextSelectionEnd() == end) {
      return true;
    }
    Bundle place = new Bundle();
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
    typing.expectCursor();
    return box.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, place);
  }

  /** The parts around a selection, from the smallest to the largest: word, sentence, all. */
  private static int[] around(String text, int start, int end, int size) {
    if (size == 3) {
      return new int[] {0, text.length()};
    }
    if (size == 2) {
      int from = start == 0 ? 0 : text.lastIndexOf('\n', start - 1) + 1;
      int to = text.indexOf('\n', end);
      return new int[] {from, to < 0 ? text.length() : to};
    }
    if (size == 1) {
      BreakIterator sentences = BreakIterator.getSentenceInstance();
      sentences.setText(text);
      int from = sentences.isBoundary(start) ? start : sentences.preceding(start);
      int to = end > start && sentences.isBoundary(end)
          ? end : end >= text.length() ? text.length() : sentences.following(end);
      while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
        to--;
      }
      return new int[] {from, Math.max(to, end)};
    }
    int from = start;
    // Behind a word, the word itself is the closest one.
    while (from > 0 && from == text.length() && Character.isWhitespace(text.charAt(from - 1))) {
      from--;
    }
    int to = from;
    while (from > 0 && !Character.isWhitespace(text.charAt(from - 1))) {
      from--;
    }
    if (from == to) {
      while (to < text.length() && Character.isWhitespace(text.charAt(to))) {
        to++;
      }
      from = to;
    }
    while (to < text.length() && !Character.isWhitespace(text.charAt(to))) {
      to++;
    }
    return new int[] {from, to};
  }

  /** Selects the word where the cursor is. */
  String selectWord(AccessibilityNodeInfo box) {
    String text = text(box);
    int cursor = Math.max(0, Math.min(box.getTextSelectionEnd(), text.length()));
    int[] word = around(text, cursor, cursor, 0);
    return select(box, text, word);
  }

  private String select(AccessibilityNodeInfo box, String text, int[] part) {
    if (part[0] == part[1]) {
      return context.getString(R.string.no_text);
    }
    if (!mark(box, part[0], part[1])) {
      return null;
    }
    return part[0] == 0 && part[1] == text.length()
        ? context.getString(R.string.all_selected)
        : text.substring(part[0], part[1]) + ", " + context.getString(R.string.selected);
  }

  /** Two fingers move apart: a word, then the sentence, the paragraph and all. Or back again. */
  String grow(AccessibilityNodeInfo box, boolean more) {
    String text = text(box);
    if (text.isEmpty()) {
      return context.getString(R.string.no_text);
    }
    int one = Math.max(0, Math.min(box.getTextSelectionStart(), text.length()));
    int two = Math.max(0, Math.min(box.getTextSelectionEnd(), text.length()));
    int start = Math.min(one, two);
    int end = Math.max(one, two);
    if (more) {
      for (int size = start == end ? 0 : 1; size < 4; size++) {
        int[] part = around(text, start, end, size);
        if (part[1] - part[0] > end - start) {
          return select(box, text, part);
        }
      }
      return context.getString(R.string.all_selected);
    }
    if (start != end) {
      // The largest part inside of what is selected, from its beginning.
      for (int size = 2; size >= 0; size--) {
        int[] part = around(text, start, start, size);
        if (part[1] > part[0] && part[0] >= start && part[1] - part[0] < end - start) {
          return select(box, text, part);
        }
      }
    }
    return mark(box, start == end ? end : start, start == end ? end : start)
        ? context.getString(R.string.none_selected) : null;
  }

  /** A double tap in the box: the cursor goes to the end, or from there to the beginning. */
  String jump(AccessibilityNodeInfo box) {
    int length = text(box).length();
    boolean atEnd = box.getTextSelectionEnd() >= length;
    int place = atEnd ? 0 : length;
    return mark(box, place, place)
        ? context.getString(atEnd ? R.string.text_start : R.string.text_end) : null;
  }

  /** What is selected, or where the cursor is. Empty for a password. */
  String describe(AccessibilityNodeInfo box) {
    String text = text(box);
    if (box.isPassword() || text.isEmpty() || box.getTextSelectionEnd() < 0) {
      return "";
    }
    if (Typing.isSelected(box)) {
      int start = Math.min(box.getTextSelectionStart(), box.getTextSelectionEnd());
      int end = Math.max(box.getTextSelectionStart(), box.getTextSelectionEnd());
      return end > text.length() ? "" : context.getString(
          R.string.selected_now, text.substring(start, end));
    }
    return context.getString(
        R.string.cursor_now, Math.min(box.getTextSelectionEnd(), text.length()), text.length());
  }

  /** Puts the last copied text at the cursor, when the app itself does not paste. */
  boolean insertCopied(AccessibilityNodeInfo box) {
    List<String> copied = Clips.get(context).list(Clips.RECENT);
    if (copied.isEmpty() || box.isPassword()) {
      return false;
    }
    int length = text(box).length();
    int start = Math.max(0, Math.min(box.getTextSelectionStart(), length));
    int end = Math.max(0, Math.min(box.getTextSelectionEnd(), length));
    return replace(box, Math.min(start, end), Math.max(start, end), copied.get(0));
  }
}
