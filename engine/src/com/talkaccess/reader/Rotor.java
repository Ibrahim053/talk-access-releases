/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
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
    RATE(R.string.rotor_rate),
    VOLUME(R.string.rotor_volume),
    VOICES(R.string.rotor_voices),
    CONTAINERS(R.string.rotor_containers),
    HEADINGS(R.string.rotor_headings),
    HEADING_1(R.string.rotor_h1),
    HEADING_2(R.string.rotor_h2),
    HEADING_3(R.string.rotor_h3),
    HEADING_4(R.string.rotor_h4),
    HEADING_5(R.string.rotor_h5),
    HEADING_6(R.string.rotor_h6),
    LANDMARKS(R.string.rotor_landmarks),
    SAME(R.string.rotor_same),
    VERTICAL(R.string.rotor_vertical),
    TEXTS(R.string.rotor_texts),
    LINKS(R.string.rotor_links),
    VISITED(R.string.rotor_visited),
    UNVISITED(R.string.rotor_unvisited),
    IMAGES(R.string.rotor_images),
    BUTTONS(R.string.rotor_buttons),
    CONTROLS(R.string.rotor_controls),
    FIELDS(R.string.rotor_fields),
    SWITCHES(R.string.rotor_switches),
    TABLES(R.string.rotor_tables),
    ROWS(R.string.rotor_rows),
    COLUMNS(R.string.rotor_columns),
    LISTS(R.string.rotor_lists),
    ARTICLES(R.string.rotor_articles),
    EDIT(R.string.rotor_edit),
    SELECTION(R.string.rotor_select),
    MISSPELLED(R.string.rotor_spelling),
    ACTIONS(R.string.rotor_actions),
    MAIN(R.string.rotor_main),
    SCROLL(R.string.rotor_scroll),
    KEYS(R.string.rotor_keys),
    GROUPED(R.string.grouped),
    HINTS(R.string.say_hints),
    PUNCTUATION(R.string.rotor_marks),
    SOUNDS(R.string.sounds),
    DUCKING(R.string.lower_others),
    DIRECT(R.string.rotor_direct),
    BRAILLE(R.string.braille),
    WRITING(R.string.writing),
    SEARCHES(R.string.rotor_searches),
    IN_PAGE(R.string.rotor_in_page),
    LIVE(R.string.camera),
    PITCH(R.string.rotor_pitch),
    ECHO(R.string.rotor_echo),
    PHONETIC(R.string.say_phonetic);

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
        case ARTICLES:
        case VISITED:
        case UNVISITED:
        case IN_PAGE:
        case HEADING_1:
        case HEADING_2:
        case HEADING_3:
        case HEADING_4:
        case HEADING_5:
        case HEADING_6:
          return item != null && Nodes.isWeb(item);
        case ROWS:
        case COLUMNS:
          return item != null && Tables.tableOf(item) != null;
        case BRAILLE:
        case EDIT:
          return item != null && item.isEditable();
        case MISSPELLED:
        case SELECTION:
          return item != null && item.isEditable() && !item.isPassword();
        case DIRECT:
        case WRITING:
          return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
        default:
          return true;
      }
    }

    /** What an item must be, for the settings that go from one item to another one, or null. */
    Nodes.Filter filter() {
      switch (this) {
        case HEADINGS:
          return Titles::isTitle;
        case LINKS:
          return Nodes::isLink;
        case CONTROLS:
          return Nodes::isActionable;
        case FIELDS:
          return AccessibilityNodeInfo::isEditable;
        case BUTTONS:
          return node -> Sounds.of(node) == Sounds.BUTTON;
        case IMAGES:
          return node -> Sounds.of(node) == Sounds.IMAGE;
        case SWITCHES:
          return AccessibilityNodeInfo::isCheckable;
        case TEXTS:
          return node -> !Nodes.isActionable(node);
        case SEARCHES:
          return Look::isSearch;
        case IN_PAGE:
          return node -> Nodes.isLink(node) && Look.target(node).indexOf('#') >= 0;
        default:
          return null;
      }
    }

    /** The name that web pages use for it, or null. */
    String web() {
      switch (this) {
        case HEADINGS:
          return "HEADING";
        case HEADING_1:
        case HEADING_2:
        case HEADING_3:
        case HEADING_4:
        case HEADING_5:
        case HEADING_6:
          return "H" + (ordinal() - HEADING_1.ordinal() + 1);
        case LINKS:
          return "LINK";
        case VISITED:
          return "VISITED_LINK";
        case UNVISITED:
          return "UNVISITED_LINK";
        case CONTROLS:
          return "CONTROL";
        case FIELDS:
          return "TEXT_FIELD";
        case BUTTONS:
          return "BUTTON";
        case IMAGES:
          return "GRAPHIC";
        case SWITCHES:
          return "CHECKBOX";
        case LANDMARKS:
          return "LANDMARK";
        case LISTS:
          return "LIST";
        case TABLES:
          return "TABLE";
        case ARTICLES:
          return "ARTICLE";
        default:
          return null;
      }
    }
  }

  /** What is in the rotor before the user changes it. The order is the one of the iPhone. */
  private static final List<Setting> USUAL =
      Arrays.asList(
          Setting.CHARACTERS, Setting.WORDS, Setting.LINES, Setting.EDIT, Setting.SELECTION,
          Setting.MISSPELLED, Setting.RATE, Setting.VOLUME,
          Setting.CONTAINERS, Setting.HEADINGS, Setting.LANDMARKS, Setting.LINKS, Setting.IMAGES,
          Setting.BUTTONS, Setting.CONTROLS, Setting.FIELDS, Setting.TABLES, Setting.ROWS,
          Setting.COLUMNS, Setting.LISTS, Setting.ACTIONS, Setting.MAIN, Setting.BRAILLE);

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

  /** The user turned the rotor in this app, so the choice for the app does not count any more. */
  private boolean turnedHere;

  private String lastApp = "";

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
    return chosen.isEmpty() ? USUAL : chosen;
  }

  private AccessibilityNodeInfo lastItem;
  private String lastName = "";

  /** Some apps tell again and again that the reader is on the same item. */
  void onItem(AccessibilityNodeInfo item, String name) {
    if (item.equals(lastItem) && name.equals(lastName)) {
      return;
    }
    lastItem = item;
    lastName = name;
    anchor = -1;
    begun = -1;
    movedTo = -1;
    resetPlace();
  }

  /** Where the part of the text begins that was spoken last, or -1. */
  private int begun = -1;

  /** Where the reader has put the cursor, in which text, and where the app said it was before. */
  private int movedTo = -1;

  private int movedFrom;
  private String movedIn = "";

  private void resetPlace() {
    position = -1;
    turned = false;
    action = 0;
    wrong = null;
  }

  /** Like the iPhone: when the app has actions for an item, up and down go through them. */
  private Setting settingFor(AccessibilityNodeInfo item) {
    String app = engine.front();
    if (!app.equals(lastApp)) {
      lastApp = app;
      turnedHere = false;
    }
    int start = turnedHere ? Settings.START_USUAL : Settings.get(context).rotorStart(app);
    if (start == Settings.START_MAIN) {
      return Setting.MAIN;
    }
    if (start == Settings.START_ACTIONS && item != null) {
      return Setting.ACTIONS;
    }
    // What the user has chosen in this app stays, also on items with actions of their own.
    if (!turnedHere && item != null && Actions.hasOwn(item)) {
      return Setting.ACTIONS;
    }
    return setting.fits(item) ? setting : Setting.CHARACTERS;
  }

  void choose(AccessibilityNodeInfo item, int step) {
    List<Setting> all = chosen(Settings.get(context).rotor);
    // An item with actions begins with them. Turning still goes on from what was chosen last, so
    // that the settings always come in the same order.
    Setting now = settingFor(item);
    int place = all.indexOf(turnedHere && setting.fits(item) ? setting : now);
    if (place < 0) {
      place = step > 0 ? -1 : all.size();
    }
    for (int i = 0; i < all.size(); i++) {
      place = (place + step + all.size()) % all.size();
      if (all.get(place).fits(item) && engine.isHere(all.get(place), item)) {
        break;
      }
    }
    Setting old = setting;
    setting = all.get(place);
    resetPlace();
    if (old != setting) {
      // Like on the iPhone, letters begin where the last word was.
      position = begun;
      String text = item == null ? "" : Nodes.name(item);
      while (setting == Setting.WORDS && position > 0 && position < text.length()
          && !Character.isWhitespace(text.charAt(position - 1))) {
        position--;
      }
    }
    turned = true;
    turnedHere = true;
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
    use(settingFor(item), item, forward, more);
  }

  /** Does it for this setting, whatever is chosen in the rotor. */
  void use(Setting now, AccessibilityNodeInfo item, boolean forward, boolean more) {
    switch (now) {
      case ACTIONS:
        chooseAction(item, forward);
        break;
      case EDIT:
        chooseAction(item, forward);
        break;
      case SELECTION:
        chooseUnit(item, forward);
        break;
      case MISSPELLED:
        nextWrong(item, forward);
        break;
      case GROUPED:
        turnOver(Settings.GROUPED, now);
        break;
      case KEYS:
        Settings typing = Settings.get(context);
        int modes = KEY_MODES.length - (((ReaderService) context).canPass() ? 0 : 1);
        int keys = (typing.keys + (forward ? 1 : modes - 1)) % modes;
        typing.stored.edit().putInt(Settings.KEYS, keys).apply();
        speaker.say(context.getString(KEY_MODES[keys]), true);
        break;
      case SCROLL:
        engine.page(item, forward);
        break;
      case CHARACTERS:
      case WORDS:
      case LINES:
      case SENTENCES:
        moveInText(item, forward);
        break;
      case MAIN:
        Loose loose = new Loose();
        Nodes.Filter main = node -> engine.isItem(node) && loose.isMain(node);
        // Where nothing looks like a post or a message, every item counts.
        boolean any = Look.hasOther(engine.root(), item, main);
        engine.moveTo(any ? main : engine::isItem, forward);
        break;
      case CONTAINERS:
        engine.moveOver(item, true, forward);
        break;
      case VERTICAL:
        engine.moveOver(item, false, forward);
        break;
      case SAME:
        int kind = item == null ? Sounds.TEXT : Sounds.of(item);
        engine.moveTo(node -> Sounds.of(node) == kind, forward);
        break;
      case HINTS:
        turnOver(Settings.HINTS, now);
        break;
      case SOUNDS:
        turnOver(Settings.SOUNDS, now);
        break;
      case DUCKING:
        turnOver(Settings.LOWER, now);
        break;
      case PUNCTUATION:
        int marks = (Settings.get(context).marks + (forward ? 1 : MARKS.length - 1)) % MARKS.length;
        Settings.get(context).stored.edit().putInt(Settings.get(context).write(Settings.MARKS), marks).apply();
        speaker.say(context.getString(MARKS[marks]), true);
        break;
      case VOICES:
        nextVoice(forward);
        break;
      case DIRECT:
        boolean direct = Settings.get(context).toggleDirect(engine.front());
        speaker.say(
            context.getString(direct ? R.string.direct_is_on : R.string.direct_is_off), true);
        break;
      case BRAILLE:
        ((ReaderService) context).perform(Gesture.BRAILLE);
        break;
      case WRITING:
        ((ReaderService) context).perform(Gesture.WRITE);
        break;
      case LIVE:
        ((ReaderService) context).perform(Gesture.SURROUNDINGS);
        break;
      case PITCH:
        Settings high = Settings.get(context);
        high.setPitch(high.pitch + (more ? 10 : -10));
        speaker.say(context.getString(R.string.pitch_now, high.pitch), true);
        break;
      case ECHO:
        Settings echoes = Settings.get(context);
        int echo = (echoes.echo + (forward ? 1 : 3)) % 4;
        echoes.stored.edit().putInt(echoes.write(Settings.ECHO), echo).apply();
        speaker.say(context.getString(R.string.echo, context.getString(ECHOES[echo])), true);
        break;
      case PHONETIC:
        turnOver(Settings.PHONETIC, now);
        break;
      case ROWS:
        engine.moveInTable(item, true, forward);
        break;
      case COLUMNS:
        engine.moveInTable(item, false, forward);
        break;
      case VOLUME:
        Look.changeVolume(context, speaker, more);
        break;
      case RATE:
        Settings settings = Settings.get(context);
        settings.setRate(settings.rate + (more ? 10 : -10));
        engine.sayRate();
        break;
      default:
        Nodes.Filter wanted = now.filter() == null ? node -> false : now.filter();
        if (now.web() == null) {
          // A browser has no name for this kind, so the reader looks for it itself.
          engine.moveTo(wanted, forward);
        } else {
          engine.moveTo(now.web(), wanted, forward);
        }
        break;
    }
  }

  private static final int[] ECHOES = {
    R.string.echo_letters, R.string.echo_words, R.string.echo_both, R.string.echo_nothing
  };

  static final int[] KEY_MODES = {
    R.string.keys_lift, R.string.keys_double, R.string.keys_direct
  };

  private static final int[] MARKS = {R.string.marks_voice, R.string.marks_some, R.string.marks_all};

  private void turnOver(String key, Setting now) {
    Settings settings = Settings.get(context);
    boolean on = !settings.isOn(key);
    settings.stored.edit().putBoolean(settings.write(key), on).apply();
    speaker.say(
        context.getString(now.title) + ": " + context.getString(on ? R.string.on : R.string.off),
        true);
  }

  /** Goes on to the next voice of the phone. The first answer comes from the new one. */
  private void nextVoice(boolean forward) {
    Settings settings = Settings.get(context);
    List<ResolveInfo> voices =
        context.getPackageManager()
            .queryIntentServices(new Intent("android.intent.action.TTS_SERVICE"), 0);
    if (voices.isEmpty()) {
      speaker.play(Sounds.EDGE);
      return;
    }
    int place = -1;
    for (int i = 0; i < voices.size(); i++) {
      if (voices.get(i).serviceInfo.packageName.equals(settings.voice)) {
        place = i;
      }
    }
    int next = place < 0 ? 0 : (place + (forward ? 1 : voices.size() - 1)) % voices.size();
    ResolveInfo voice = voices.get(next);
    settings.stored.edit()
        .putBoolean(Settings.VOICE_AUTO, false)
        .putString(Settings.VOICE, voice.serviceInfo.packageName).apply();
    settings.reload();
    speaker.say(String.valueOf(voice.loadLabel(context.getPackageManager())), true);
  }

  private List<Actions.Action> actionsOf(AccessibilityNodeInfo item) {
    return settingFor(item) == Setting.EDIT
        ? Actions.toEdit(context, item, engine.typing())
        : Actions.of(context, item, engine.typing());
  }

  private void chooseAction(AccessibilityNodeInfo item, boolean forward) {
    if (item == null) {
      // Nothing is chosen on this screen yet, so it begins with the first item.
      engine.first(true);
      return;
    }
    List<Actions.Action> all = actionsOf(item);
    action = (action + (forward ? 1 : -1) + all.size()) % all.size();
    actionTitle = all.get(action).title;
    speaker.say(actionTitle, true);
  }

  private String actionTitle = "";

  /** Does the chosen action. Returns false when only a press is wanted. */
  boolean act(AccessibilityNodeInfo item) {
    if (item != null && wrong != null && chosenBetter >= 0) {
      Spelling.Wrong word = wrong;
      String better = word.better.get(chosenBetter);
      wrong = null;
      boolean done = Edits.text(item).equals(wrongText)
          && engine.typing().edits.replace(item, word.start, word.end, better);
      speaker.play(done ? Sounds.DONE : Sounds.ERROR);
      speaker.say(
          done ? context.getString(R.string.replaced, better)
              : context.getString(R.string.act_failed),
          true);
      return true;
    }
    if (action == 0 || item == null) {
      return false;
    }
    List<Actions.Action> all = actionsOf(item);
    if (action >= all.size() || !all.get(action).title.equals(actionTitle)) {
      // The app has changed its actions since the user has heard this one.
      action = -1;
      for (int i = 0; i < all.size(); i++) {
        if (all.get(i).title.equals(actionTitle)) {
          action = i;
        }
      }
      if (action < 0) {
        action = 0;
        speaker.play(Sounds.ERROR);
        speaker.say(context.getString(R.string.act_failed), true);
        return true;
      }
    }
    if (action < all.size() && all.get(action).id == Actions.SELECT) {
      action = 0;
      changeSelecting(item);
      return true;
    }
    String answer = action < all.size() ? all.get(action).run(context, item) : null;
    action = 0;
    if (answer == null) {
      speaker.play(Sounds.ERROR);
      speaker.say(context.getString(R.string.act_failed), true);
    } else {
      speaker.play(Sounds.DONE);
      speaker.say(answer, true);
    }
    return true;
  }

  private void changeSelecting(AccessibilityNodeInfo item) {
    boolean on = anchor < 0;
    head = Math.max(0, item.getTextSelectionEnd());
    anchor = on ? head : -1;
    speaker.play(Sounds.CLICK);
    int text = Settings.get(context).noHints ? R.string.rotor_select : R.string.selecting;
    speaker.say(context.getString(on ? text : R.string.selecting_end), true);
  }

  /** How much a swipe selects, like in the text selection of the iPhone. The last one is all. */
  private static final Setting[] UNITS = {
    Setting.CHARACTERS, Setting.WORDS, Setting.LINES, Setting.SENTENCES, null
  };

  private int chosenUnit;

  /** The unit while a swipe selects, or null. */
  private Setting unit;

  private void chooseUnit(AccessibilityNodeInfo item, boolean forward) {
    chosenUnit = (chosenUnit + (forward ? 1 : UNITS.length - 1)) % UNITS.length;
    if (UNITS[chosenUnit] != null) {
      speaker.say(context.getString(UNITS[chosenUnit].title), true);
      return;
    }
    CharSequence text = item.getText();
    anchor = 0;
    head = text == null ? 0 : text.length();
    engine.typing().select(item, true);
  }

  /** Goes to the next word that looks wrong and selects it, so that typing writes over it. */
  private void nextWrong(AccessibilityNodeInfo item, boolean forward) {
    CharSequence given = item.getText();
    String text = given == null || item.isShowingHintText() ? "" : given.toString();
    if (text.isEmpty()) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.spelling_none), true);
      return;
    }
    Spelling.find(
        context, text, words -> engine.post(() -> goToWrong(item, text, words, forward)));
  }

  private void goToWrong(
      AccessibilityNodeInfo item, String text, List<Spelling.Wrong> all, boolean forward) {
    if (!item.refresh() || !text.contentEquals(item.getText() == null ? "" : item.getText())) {
      // The user went on writing.
      return;
    }
    if (all == null) {
      speaker.play(Sounds.ERROR);
      speaker.say(context.getString(R.string.spelling_missing), true);
      return;
    }
    int from = forward ? item.getTextSelectionEnd() : item.getTextSelectionStart();
    if (from >= text.length() && forward) {
      // The cursor is at the end after typing, so the search starts at the beginning.
      from = -1;
    }
    Spelling.Wrong found = null;
    for (Spelling.Wrong word : all) {
      if (word.end <= text.length()
          && (forward ? found == null && word.start >= from : word.end <= from)) {
        found = word;
      }
    }
    if (found == null) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.spelling_none), true);
      return;
    }
    Bundle place = new Bundle();
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, found.start);
    place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, found.end);
    engine.typing().expectCursor();
    item.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, place);
    String word = text.substring(found.start, found.end);
    wrong = found;
    wrongText = text;
    chosenBetter = -1;
    speaker.say(
        found.better.isEmpty()
            ? word : word + ", " + context.getString(R.string.spelling_better, found.better.get(0)),
        true);
  }

  /** The wrong word where the user is, and which better one he has chosen. */
  private Spelling.Wrong wrong;

  private String wrongText = "";
  private int chosenBetter = -1;

  /** Swipes to the side go through the better words. Returns false when there is none to choose. */
  boolean chooseBetter(boolean forward) {
    if (!turned || setting != Setting.MISSPELLED || wrong == null || wrong.better.isEmpty()) {
      return false;
    }
    int count = wrong.better.size();
    chosenBetter =
        chosenBetter < 0 ? forward ? 0 : count - 1
            : (chosenBetter + (forward ? 1 : count - 1)) % count;
    speaker.say(wrong.better.get(chosenBetter), true);
    return true;
  }

  /** Whether swipes to the side select now. The user has turned the rotor to it in this box. */
  boolean isSelecting() {
    return turned && setting == Setting.SELECTION;
  }

  /** Selects more or less of the text. */
  void extend(AccessibilityNodeInfo item, boolean forward) {
    if (item == null) {
      speaker.play(Sounds.EDGE);
      return;
    }
    if (anchor < 0) {
      anchor = Math.max(0, item.getTextSelectionStart());
      head = Math.max(0, item.getTextSelectionEnd());
    }
    unit = UNITS[chosenUnit] == null ? Setting.CHARACTERS : UNITS[chosenUnit];
    try {
      moveInText(item, forward);
    } finally {
      unit = null;
    }
  }

  private void moveInText(AccessibilityNodeInfo item, boolean forward) {
    if (item == null) {
      // Nothing is chosen on this screen yet, so it begins with the first item.
      engine.first(true);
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
    if ((unit == null ? setting : unit) == Setting.LINES && !selecting
        && moveByLine(item, text, editable, forward)) {
      return;
    }
    anchor = Math.min(anchor, text.length());
    int cursor = editable ? item.getTextSelectionEnd() : -1;
    // Some boxes do not tell where the cursor is, or they go on telling the old place.
    boolean untold = editable && movedTo >= 0 && movedIn.equals(text)
        && (cursor < 0 || cursor == movedFrom);
    int from = selecting ? head : untold ? movedTo : editable ? cursor : position;
        from = Math.max(0, Math.min(from, text.length()));
    int to = next(text, from, forward);
    if (to == from) {
      sayEdge(forward);
      return;
    }
    begun = Math.min(from, to);
    if (editable) {
      movedFrom = cursor;
      movedTo = to;
      movedIn = text;
      Bundle place = new Bundle();
      int start = selecting ? Math.min(anchor, to) : to;
      int end = selecting ? Math.max(anchor, to) : to;
      place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
      place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
      head = to;
      speaker.play(Sounds.KEY);
      engine.typing().expectCursor();
      item.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, place);
    }
    position = to;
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

  private void sayEdge(boolean atEnd) {
    speaker.play(Sounds.EDGE);
    speaker.say(context.getString(atEnd ? R.string.text_end : R.string.text_start), true);
  }

  /** Whether the next event about moving in a text shall be spoken. */
  private long lineAt;

  private boolean lineForward;

  /**
   * Goes on by one line as it is on the screen. Only the app knows where it breaks a long line.
   * Returns false when the app does not tell.
   */
  private boolean moveByLine(
      AccessibilityNodeInfo item, String text, boolean editable, boolean forward) {
    int line = AccessibilityNodeInfo.MOVEMENT_GRANULARITY_LINE;
    if (item.isPassword() || (item.getMovementGranularities() & line) == 0) {
      return false;
    }
    if (!editable && position == (forward ? text.length() : 0)) {
      sayEdge(forward);
      return true;
    }
    int from = item.getTextSelectionEnd();
    Bundle how = new Bundle();
    how.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, line);
    how.putBoolean(AccessibilityNodeInfo.ACTION_ARGUMENT_EXTEND_SELECTION_BOOLEAN, false);
    engine.typing().expectCursor();
    lineAt = SystemClock.uptimeMillis();
    lineForward = forward;
    boolean done =
        item.performAction(
            forward
                ? AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
                : AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY,
            how);
    if (!done) {
      lineAt = 0;
      // The app may still have its place at the end, although the user has heard nothing yet.
      if (editable ? from != (forward ? text.length() : 0) : position < 0) {
        return false;
      }
      sayEdge(forward);
    } else if (editable) {
      speaker.play(Sounds.KEY);
    }
    return true;
  }

  /** The app tells which part of a text it has gone over. */
  void onPassed(String text, int from, int to) {
    if (SystemClock.uptimeMillis() - lineAt > 1000 || from < 0 || to > text.length() || from >= to) {
      return;
    }
    lineAt = 0;
    begun = from;
    position = lineForward ? to : from;
    String part = text.substring(from, to).trim();
    speaker.say(spell(part.isEmpty() ? "\n" : part, symbolNames), true);
  }

  private int next(String text, int from, boolean forward) {
    switch (unit == null ? setting : unit) {
      case WORDS:
        int end = word(text, from, forward);
        // Like on the iPhone, the cursor goes behind the space, but a selection ends before it.
        while (forward && unit == null && anchor < 0 && end < text.length()
            && (text.charAt(end) == ' ' || text.charAt(end) == '\u00a0')) {
          end++;
        }
        return end;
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
