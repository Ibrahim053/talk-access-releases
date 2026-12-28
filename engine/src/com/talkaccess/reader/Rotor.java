/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Swiping up and down moves by the setting that is chosen here. */
final class Rotor {

  enum Setting {
    CHARACTERS(R.string.rotor_chars),
    WORDS(R.string.rotor_words),
    LINES(R.string.rotor_lines),
    SENTENCES(R.string.rotor_sentences),
    ACTIONS(R.string.rotor_actions),
    SCROLL(R.string.rotor_scroll),
    HEADINGS(R.string.rotor_headings),
    CONTROLS(R.string.rotor_controls),
    FIELDS(R.string.rotor_fields),
    LINKS(R.string.rotor_links),
    LANDMARKS(R.string.rotor_landmarks),
    LISTS(R.string.rotor_lists),
    TABLES(R.string.rotor_tables),
    IMAGES(R.string.rotor_images),
    ROWS(R.string.rotor_rows),
    COLUMNS(R.string.rotor_columns),
    RATE(R.string.rotor_rate),
    VOLUME(R.string.rotor_volume);

    final int title;

    Setting(int title) {
      this.title = title;
    }

    /** Some settings are only for web pages, and some only for tables. */
    boolean fits(AccessibilityNodeInfo item) {
      switch (this) {
        case LANDMARKS:
        case LISTS:
        case TABLES:
        case IMAGES:
          return item != null && Nodes.isWeb(item);
        case ROWS:
        case COLUMNS:
          return item != null && Tables.tableOf(item) != null;
        default:
          return true;
      }
    }
  }

  private final Context context;
  private final Engine engine;
  private final Speaker speaker;
  private final String[] symbolNames;
  private Setting setting = Setting.CHARACTERS;

  /** The place in the text of the item. */
  private int position;

  /** Where a selection has begun, or -1, and where it ends now. */
  private int anchor = -1;

  private int head;

  /** The action that the next double tap does. 0 is only pressing. */
  private int action;

  /** The user turned the rotor on this item, so its actions do not come first any more. */
  private boolean turned;

  Rotor(Context context, Engine engine, Speaker speaker) {
    this.context = context;
    this.engine = engine;
    this.speaker = speaker;
    symbolNames = context.getResources().getStringArray(R.array.symbol_names);
  }

  /** The settings that the user wants in the rotor, in his order. */
  static List<Setting> chosen(String names) {
    List<Setting> chosen = new ArrayList<>();
    for (String name : names.split(",")) {
      for (Setting setting : Setting.values()) {
        if (setting.name().equals(name) && !chosen.contains(setting)) {
          chosen.add(setting);
        }
      }
    }
    return chosen.isEmpty() ? Arrays.asList(Setting.values()) : chosen;
  }

  void onNewItem() {
    anchor = -1;
    resetPlace();
  }

  private void resetPlace() {
    position = -1;
    turned = false;
    action = 0;
  }

  /** Like the iPhone: when the app has actions for an item, up and down go through them. */
  private Setting settingFor(AccessibilityNodeInfo item) {
    if (!turned && item != null && Actions.hasOwn(item)) {
      return Setting.ACTIONS;
    }
    return setting.fits(item) ? setting : Setting.CHARACTERS;
  }

  void choose(AccessibilityNodeInfo item, int step) {
    List<Setting> all = chosen(Settings.get(context).rotor);
    int place = all.indexOf(settingFor(item));
    if (place < 0) {
      place = step > 0 ? -1 : all.size();
    }
    for (int i = 0; i < all.size(); i++) {
      place = (place + step + all.size()) % all.size();
      if (all.get(place).fits(item)) {
        break;
      }
    }
    setting = all.get(place);
    resetPlace();
    turned = true;
    speaker.say(context.getString(setting.title), true);
  }

  /**
   * Does what swiping up or down means now.
   *
   * @param more whether a value goes up. Swiping up means more, and also the item before.
   */
  void move(AccessibilityNodeInfo item, boolean forward, boolean more) {
    if (item != null && Actions.isSlider(item)) {
      engine.slide(item, more);
      return;
    }
    Setting now = settingFor(item);
    switch (now) {
      case ACTIONS:
        chooseAction(item, forward);
        break;
      case SCROLL:
        engine.page(item, forward);
        break;
      case FIELDS:
        engine.moveTo("TEXT_FIELD", AccessibilityNodeInfo::isEditable, forward);
        break;
      case CHARACTERS:
      case WORDS:
      case LINES:
      case SENTENCES:
        moveInText(item, forward);
        break;
      case HEADINGS:
        engine.moveTo("HEADING", Nodes::isHeading, forward);
        break;
      case CONTROLS:
        engine.moveTo("CONTROL", Nodes::isActionable, forward);
        break;
      case LINKS:
        engine.moveTo("LINK", Nodes::isLink, forward);
        break;
      case LANDMARKS:
        engine.moveTo("LANDMARK", node -> false, forward);
        break;
      case LISTS:
        engine.moveTo("LIST", node -> false, forward);
        break;
      case TABLES:
        engine.moveTo("TABLE", node -> false, forward);
        break;
      case IMAGES:
        engine.moveTo("GRAPHIC", node -> false, forward);
        break;
      case ROWS:
        engine.moveInTable(item, true, forward);
        break;
      case COLUMNS:
        engine.moveInTable(item, false, forward);
        break;
      case VOLUME:
        engine.changeVolume(more);
        break;
      case RATE:
        Settings settings = Settings.get(context);
        settings.setRate(settings.rate + (more ? 10 : -10));
        engine.sayRate();
        break;
    }
  }

  private void chooseAction(AccessibilityNodeInfo item, boolean forward) {
    if (item == null) {
      speaker.play(speaker.edgeSound);
      return;
    }
    List<Actions.Action> all = Actions.of(context, item);
    action = (action + (forward ? 1 : -1) + all.size()) % all.size();
    speaker.say(all.get(action).title, true);
  }

  /** Does the chosen action. Returns false when only a press is wanted. */
  boolean act(AccessibilityNodeInfo item) {
    if (action == 0 || item == null) {
      return false;
    }
    List<Actions.Action> all = Actions.of(context, item);
    if (action < all.size() && all.get(action).id == Actions.SELECT) {
      action = 0;
      changeSelecting(item);
      return true;
    }
    String answer = action < all.size() ? all.get(action).run(context, item) : null;
    action = 0;
    if (answer == null) {
      speaker.play(speaker.edgeSound);
      speaker.say(context.getString(R.string.act_failed), true);
    } else {
      speaker.play(speaker.clickSound);
      speaker.say(answer, true);
    }
    return true;
  }

  private void changeSelecting(AccessibilityNodeInfo item) {
    boolean on = anchor < 0;
    head = Math.max(0, item.getTextSelectionEnd());
    anchor = on ? head : -1;
    speaker.play(speaker.clickSound);
    speaker.say(context.getString(on ? R.string.selecting : R.string.selecting_end), true);
  }

  private void moveInText(AccessibilityNodeInfo item, boolean forward) {
    if (item == null) {
      speaker.play(speaker.edgeSound);
      return;
    }
    boolean editable = item.isEditable() && !item.isPassword();
    CharSequence given = editable ? item.getText() : Nodes.name(item);
    String text = given == null ? "" : given.toString();
    if (text.isEmpty()) {
      speaker.say(context.getString(R.string.no_text), true);
      return;
    }
    boolean selecting = editable && anchor >= 0;
    anchor = Math.min(anchor, text.length());
    int from = selecting ? head : editable ? item.getTextSelectionEnd() : position;
    boolean fresh = !editable && position < 0;
    from = Math.max(0, Math.min(from, text.length()));
    int to = next(text, from, forward);
    if (to == from) {
      speaker.play(speaker.edgeSound);
      return;
    }
    if (editable) {
      Bundle place = new Bundle();
      int start = selecting ? Math.min(anchor, to) : to;
      int end = selecting ? Math.max(anchor, to) : to;
      place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
      place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
      head = to;
      engine.expectCursor();
      item.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, place);
    }
    position = to;
    if (!fresh && !editable && !forward && to == 0 && from == 0) {
      speaker.play(speaker.edgeSound);
      return;
    }
    String part = text.substring(Math.min(from, to), Math.max(from, to));
    if (selecting) {
      boolean more = Math.abs(to - anchor) > Math.abs(from - anchor);
      speaker.say(
          spell(part) + ", "
              + context.getString(more ? R.string.selected : R.string.unselected),
          true);
      return;
    }
    if (setting != Setting.CHARACTERS && settingFor(item) != Setting.CHARACTERS) {
      String words = part.trim();
      speaker.say(spell(words.isEmpty() ? "\n" : words, symbolNames), true);
      return;
    }
    speaker.say(spell(part), true);
    if (Settings.get(context).phonetic) {
      engine.sayLater(Marks.word(context, part));
    }
  }

  private int next(String text, int from, boolean forward) {
    switch (setting) {
      case WORDS:
        return word(text, from, forward);
      case LINES:
        return line(text, from, forward);
      case SENTENCES:
        return sentence(text, from, forward);
      default:
        return character(text, from, forward);
    }
  }

  /** The app does not tell where it breaks a long line, so a line ends where its writer ended it. */
  private static int line(String text, int from, boolean forward) {
    if (forward) {
      int end = text.indexOf('\n', from);
      return end < 0 ? text.length() : end + 1;
    }
    return from < 2 ? 0 : text.lastIndexOf('\n', from - 2) + 1;
  }

  private static int sentence(String text, int from, boolean forward) {
    BreakIterator sentences = BreakIterator.getSentenceInstance();
    sentences.setText(text);
    int place = forward
        ? from >= text.length() ? BreakIterator.DONE : sentences.following(from)
        : from <= 0 ? BreakIterator.DONE : sentences.preceding(from);
    return place == BreakIterator.DONE ? from : place;
  }

  private static int character(String text, int from, boolean forward) {
    if (forward) {
      return from >= text.length() ? from : text.offsetByCodePoints(from, 1);
    }
    return from <= 0 ? from : text.offsetByCodePoints(from, -1);
  }

  private static int word(String text, int from, boolean forward) {
    int place = from;
    if (forward) {
      while (place < text.length() && Character.isWhitespace(text.charAt(place))) {
        place++;
      }
      while (place < text.length() && !Character.isWhitespace(text.charAt(place))) {
        place++;
      }
    } else {
      while (place > 0 && Character.isWhitespace(text.charAt(place - 1))) {
        place--;
      }
      while (place > 0 && !Character.isWhitespace(text.charAt(place - 1))) {
        place--;
      }
    }
    return place;
  }

  /** Voices are silent for a symbol alone, so it gets its name. */
  String spell(String text) {
    if (text.length() == 1 && Character.isUpperCase(text.charAt(0))
        && Settings.get(context).capitals) {
      return context.getString(R.string.capital, text);
    }
    return spell(text, symbolNames);
  }

  static String spell(String text, String[] symbolNames) {
    if (text.length() == 1) {
      int symbol = Marks.ALL.indexOf(text.charAt(0));
      if (symbol >= 0 && symbol < symbolNames.length) {
        return symbolNames[symbol];
      }
    }
    return text;
  }
}
