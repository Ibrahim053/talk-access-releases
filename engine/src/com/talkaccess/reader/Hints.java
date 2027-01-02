/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import java.util.regex.Pattern;

/** Takes out what some apps write into the names of their items, such as "double tap to open". */
final class Hints {

  private static final int LONGEST = 250;

  private static final Pattern ENGLISH =
      Pattern.compile(
          "[,.;:\\n-]\\s*(?:double[- ]?tap|tap twice|touch (?:and|&) hold|press (?:and|&) hold"
              + "|tap (?:and|&) hold|long[- ]press|swipe (?:up|down|left|right))\\b[^\\n]*$",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern ARABIC =
      Pattern.compile(
          "[,،.;:\\n-]\\s*(?:انقر|اضغط|المس|اسحب|مرر|مرّر)[^\\n]*"
              + "(?:مزدوج|مرتين|نقرتين|مطول|الاستمرار|التثبيت|لأعلى|لأسفل)[^\\n]*$");

  private Hints() {}

  /** A text that is nothing but a hint stays, or the item would have no name. */
  static String without(String name) {
    if (name.length() > LONGEST) {
      return name;
    }
    String rest = ARABIC.matcher(ENGLISH.matcher(name).replaceFirst("")).replaceFirst("").trim();
    return rest.isEmpty() ? name : rest;
  }
}
