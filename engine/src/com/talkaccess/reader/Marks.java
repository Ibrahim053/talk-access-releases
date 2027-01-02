/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;

/** Marks and letters that need a name to be heard. */
final class Marks {

  /** In the order of the names in symbol_names. The space and the new line are the last ones. */
  static final String ALL = ".,\u060C?\u061F!:;-_/\\@#*+=()%&$'\" \n";

  /** The ones that a voice often leaves out, and that change what a text means. */
  private static final String SOME = "_/\\@#*+=%&$";

  private static final char FIRST_ARABIC = '\u0621';

  private Marks() {}

  /** Puts the names of the marks into the text. 0: none, 1: some, 2: all. */
  static String name(Context context, String given, int level) {
    String text = Settings.get(context).noHints ? Hints.without(given) : given;
    if (level == 0 || text.isEmpty()) {
      return text;
    }
    String[] names = null;
    StringBuilder result = new StringBuilder(text.length() + 32);
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      int place = Character.isLetterOrDigit(c) || Character.isWhitespace(c) ? -1 : ALL.indexOf(c);
      if (place < 0 || level == 1 && SOME.indexOf(c) < 0) {
        result.append(c);
        continue;
      }
      if (names == null) {
        names = context.getResources().getStringArray(R.array.symbol_names);
      }
      if (result.length() > 0 && !Character.isWhitespace(result.charAt(result.length() - 1))) {
        result.append(' ');
      }
      result.append(names[place]);
      if (i + 1 < text.length() && !Character.isWhitespace(text.charAt(i + 1))) {
        result.append(' ');
      }
    }
    return names == null ? text : result.toString().trim();
  }

  /** A word that begins with the letter, or an empty text. */
  static String word(Context context, String letter) {
    if (letter.length() != 1) {
      return "";
    }
    char c = Character.toLowerCase(letter.charAt(0));
    if (c >= 'a' && c <= 'z') {
      return context.getResources().getStringArray(R.array.letter_words)[c - 'a'];
    }
    int place = c - FIRST_ARABIC;
    String[] arabic = context.getResources().getStringArray(R.array.letter_words_arabic);
    // The list goes through the letters as they stand in Unicode. A dash is not a letter.
    if (place < 0 || place >= arabic.length || arabic[place].equals("-")) {
      return "";
    }
    return arabic[place];
  }
}
