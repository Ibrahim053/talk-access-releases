/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.text.TextDirectionHeuristics;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The keys with which VoiceOver moves and selects in a text while the user writes on a connected
 * keyboard: Alt is the Option key, and the Windows key is the Command key. Used on the thread of
 * the engine, apart from {@link #isFor}.
 */
final class EditKeys {

  private final Context context;
  private final Engine engine;
  private final Speaker speaker;

  /** Where selecting with Shift began, and where it is now. Android only tells the two ends. */
  private int anchor = -1;

  private int head = -1;

  EditKeys(Context context, Engine engine, Speaker speaker) {
    this.context = context;
    this.engine = engine;
    this.speaker = speaker;
  }

  static boolean isFor(KeyEvent event) {
    if (event.isCtrlPressed() || event.isAltPressed() == event.isMetaPressed()) {
      return false;
    }
    int code = event.getKeyCode();
    boolean letter =
        code == KeyEvent.KEYCODE_Z
            || !event.isShiftPressed()
                && (code == KeyEvent.KEYCODE_A || code == KeyEvent.KEYCODE_C
                    || code == KeyEvent.KEYCODE_X || code == KeyEvent.KEYCODE_V);
    return Keys.isArrow(code) || event.isMetaPressed() && letter;
  }

  /** Returns false when the user is on a text box, but does not write in it. */
  boolean run(KeyEvent event) {
    AccessibilityNodeInfo box = engine.editor();
    if (box == null || !box.refresh() || !box.isFocused()) {
      return false;
    }
    Log.i("TalkAccessGesture", "edit key " + event.getKeyCode());
    switch (event.getKeyCode()) {
      case KeyEvent.KEYCODE_A:
        engine.typing().select(box, true);
        break;
      case KeyEvent.KEYCODE_C:
        engine.edit(AccessibilityNodeInfo.ACTION_COPY);
        break;
      case KeyEvent.KEYCODE_X:
        engine.edit(AccessibilityNodeInfo.ACTION_CUT);
        break;
      case KeyEvent.KEYCODE_V:
        engine.edit(AccessibilityNodeInfo.ACTION_PASTE);
        break;
      case KeyEvent.KEYCODE_Z:
        engine.undo(!event.isShiftPressed());
        break;
      default:
        move(box, event);
        break;
    }
    return true;
  }

  private void move(AccessibilityNodeInfo box, KeyEvent event) {
    String text = Edits.text(box);
    if (text.isEmpty()) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.no_text), true);
      return;
    }
    int length = text.length();
    int one = Math.max(0, Math.min(box.getTextSelectionStart(), length));
    int two = Math.max(0, Math.min(box.getTextSelectionEnd(), length));
    boolean known =
        one != two && Math.min(anchor, head) == Math.min(one, two)
            && Math.max(anchor, head) == Math.max(one, two);
    if (!known) {
      anchor = one;
      head = two;
    }
    boolean select = event.isShiftPressed();
    int from = head;
    int to = target(box, text, from, event);
    if (!select) {
      anchor = to;
    }
    head = to;
    int start = Math.min(anchor, to);
    int end = Math.max(anchor, to);
    if (to == from && (select || one == two)) {
      speaker.play(Sounds.EDGE);
      speaker.say(place(box, text, to), true);
      return;
    }
    if (!engine.typing().edits.mark(box, start, end)) {
      speaker.play(Sounds.ERROR);
      speaker.say(context.getString(R.string.act_failed), true);
      return;
    }
    speaker.play(Sounds.KEY);
    String passed = text.substring(Math.min(from, to), Math.max(from, to)).trim();
    if (select && !box.isPassword()) {
      boolean more = Math.abs(to - anchor) > Math.abs(from - anchor);
      speaker.say(
          spell(passed) + ", " + context.getString(more ? R.string.selected : R.string.unselected),
          true);
    } else if (event.isAltPressed() && isAside(event) && !box.isPassword()) {
      speaker.say(spell(passed), true);
    } else {
      speaker.say(place(box, text, to), true);
    }
  }

  private String spell(String text) {
    return Rotor.spell(
        text.isEmpty() ? "\n" : text, context.getResources().getStringArray(R.array.symbol_names));
  }

  /** The word at the cursor, or that the text begins or ends here. */
  private String place(AccessibilityNodeInfo box, String text, int at) {
    if (at == 0 || at == text.length() || box.isPassword()) {
      return context.getString(at == 0 ? R.string.text_start : R.string.text_end);
    }
    boolean before = text.charAt(at) == '\n' || Character.isWhitespace(text.charAt(at));
    int other = Rotor.word(text, at, !before);
    return spell(text.substring(Math.min(at, other), Math.max(at, other)).trim());
  }

  private static boolean isAside(KeyEvent event) {
    return event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT
        || event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT;
  }

  private int target(AccessibilityNodeInfo box, String text, int from, KeyEvent event) {
    int code = event.getKeyCode();
    boolean forward = code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN;
    int length = text.length();
    if (box.isPassword()) {
      return forward ? length : 0;
    }
    int first = from == 0 ? 0 : text.lastIndexOf('\n', from - 1) + 1;
    int last = text.indexOf('\n', from);
    last = last < 0 ? length : last;
    if (isAside(event)) {
      if (TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, first, last - first)) {
        // In Arabic a text goes on to the left.
        forward = !forward;
      }
      return event.isAltPressed()
          ? Rotor.word(text, from, forward) : edge(box, text, from, first, last, forward);
    }
    if (event.isMetaPressed()) {
      return forward ? length : 0;
    }
    if (forward) {
      if (from == last && last < length) {
        last = text.indexOf('\n', last + 1);
      }
      return last < 0 ? length : last;
    }
    return from == first && first > 0 ? text.lastIndexOf('\n', first - 2) + 1 : first;
  }

  /** Where the line ends as it is on the screen, or the paragraph when the app does not tell. */
  private static int edge(
      AccessibilityNodeInfo box, String text, int from, int first, int last, boolean forward) {
    int[] rows = box.isMultiLine() && first < last ? Pieces.rows(box, text.length()) : null;
    int at = from == last ? last - 1 : from;
    if (rows == null || rows[at] < 0) {
      return forward ? last : first;
    }
    int place = at;
    if (forward) {
      while (place + 1 < last && Math.abs(rows[place + 1] - rows[at]) < 3) {
        place++;
      }
      // The place behind the last space of a broken line already belongs to the next one.
      return place + 1 >= last ? last : place;
    }
    while (place > first && Math.abs(rows[place - 1] - rows[at]) < 3) {
      place--;
    }
    return place;
  }
}
