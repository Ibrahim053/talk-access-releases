/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import java.util.HashMap;
import java.util.Map;

/**
 * Turns braille cells into text, letter by letter, in Arabic or English. A cell is a number in
 * which dot 1 is the lowest bit.
 */
final class Braille {

  static final int NUMBER = cell("3456");
  private static final int CAPITAL = cell("6");
  private static final int DOT_4 = cell("4");
  private static final int DOT_5 = cell("5");
  private static final int QUESTION = cell("236");

  private static final Map<Integer, String> ENGLISH = new HashMap<>();
  private static final Map<Integer, String> ARABIC = new HashMap<>();
  private static final Map<Integer, String> DIGITS = new HashMap<>();

  static {
    String[] latin = {
      "1", "12", "14", "145", "15", "124", "1245", "125", "24", "245", "13", "123", "134", "1345",
      "135", "1234", "12345", "1235", "234", "2345", "136", "1236", "2456", "1346", "13456", "1356"
    };
    for (int i = 0; i < latin.length; i++) {
      ENGLISH.put(cell(latin[i]), String.valueOf((char) ('a' + i)));
      if (i < 10) {
        DIGITS.put(cell(latin[i]), String.valueOf((i + 1) % 10));
      }
    }
    put(ENGLISH, "2", ",", "23", ";", "25", ":", "256", ".", "236", "?", "235", "!", "3", "'",
        "36", "-", "2356", "\"", "126", "(", "345", ")", "34", "/");
    put(DIGITS, "2", ",", "256", ".", "36", "-", "34", "/", "25", ":");
    // The usual Arabic braille, letter by letter.
    put(ARABIC, "3", "\u0621", "345", "\u0622", "34", "\u0623", "1256", "\u0624", "46", "\u0625",
        "13456", "\u0626", "1", "\u0627", "12", "\u0628", "16", "\u0629", "2345", "\u062A",
        "1456", "\u062B", "245", "\u062C", "156", "\u062D", "1346", "\u062E", "145", "\u062F",
        "2346", "\u0630", "1235", "\u0631", "1356", "\u0632", "234", "\u0633", "146", "\u0634",
        "12346", "\u0635", "1246", "\u0636", "23456", "\u0637", "123456", "\u0638",
        "12356", "\u0639", "126", "\u063A", "124", "\u0641", "12345", "\u0642", "13", "\u0643",
        "123", "\u0644", "134", "\u0645", "1345", "\u0646", "125", "\u0647", "2456", "\u0648",
        "135", "\u0649", "24", "\u064A", "1236", "\u0644\u0627");
    put(ARABIC, "2", "\u064E", "15", "\u0650", "136", "\u064F", "23", "\u064B", "26", "\u064C",
        "35", "\u064D", "6", "\u0651", "25", "\u0652");
    put(ARABIC, "256", ".", "235", "!", "2356", "\"", "356", ")", "36", "-");
  }

  /** What comes before the next cell and is not written alone. */
  private int prefix;

  private boolean number;
  private boolean arabic;

  Braille(boolean arabic) {
    this.arabic = arabic;
  }

  static int cell(String dots) {
    int cell = 0;
    for (int i = 0; i < dots.length(); i++) {
      cell |= 1 << (dots.charAt(i) - '1');
    }
    return cell;
  }

  private static void put(Map<Integer, String> table, String... pairs) {
    for (int i = 0; i < pairs.length; i += 2) {
      table.put(cell(pairs[i]), pairs[i + 1]);
    }
  }

  boolean isArabic() {
    return arabic;
  }

  void setArabic(boolean arabic) {
    this.arabic = arabic;
    reset();
  }

  /** After a space, a deleted letter or a new text. */
  void reset() {
    prefix = 0;
    number = false;
  }

  /**
   * Returns the text of the cell, an empty text when it only changes the next one, or null when no
   * letter has this cell. A text that begins with a backspace takes the place of the last letter.
   *
   * @param after whether it stands after a letter, and not at the beginning of a word
   */
  String type(int cell, boolean after) {
    int before = prefix;
    prefix = 0;
    if (cell == NUMBER) {
      number = true;
      return "";
    }
    if (number) {
      String digit = DIGITS.get(cell);
      if (digit != null) {
        return digit;
      }
      number = false;
    }
    if (before == DOT_4) {
      return cell == cell("1") ? "@" : null;
    }
    if (before == DOT_5 && (cell == cell("2") || cell == cell("23"))) {
      // In Arabic the comma begins like the colon and the semicolon.
      return cell == cell("2") ? "\b:" : "\b\u061B";
    }
    if (cell == DOT_4) {
      prefix = cell;
      return "";
    }
    if (arabic && cell == DOT_5) {
      prefix = cell;
      return "\u060C";
    }
    if (!arabic) {
      if (cell == CAPITAL) {
        prefix = CAPITAL;
        return "";
      }
      String text = ENGLISH.get(cell);
      return text != null && before == CAPITAL ? text.toUpperCase(java.util.Locale.ROOT) : text;
    }
    if (cell == QUESTION) {
      return after ? "\u061F" : "(";
    }
    return ARABIC.get(cell);
  }
}
