/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONException;
import org.json.JSONObject;

/** The dictionary of the user: words that the reader says in another way. */
final class Words {

  private static final String WORDS = "words";

  private static Words instance;

  private final SharedPreferences stored;

  /** Replaced as a whole with each change, so that the speech never waits. */
  private volatile Map<String, String> words;

  private volatile boolean paused;

  private Words(Context context) {
    stored = Store.settings(context, WORDS);
    words = read();
  }

  static synchronized Words get(Context context) {
    if (instance == null) {
      instance = new Words(context.getApplicationContext());
    }
    return instance;
  }

  private static Map<String, String> empty() {
    return new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  }

  private Map<String, String> read() {
    Map<String, String> found = empty();
    try {
      JSONObject all = new JSONObject(stored.getString(WORDS, "{}"));
      for (java.util.Iterator<String> keys = all.keys(); keys.hasNext(); ) {
        String key = keys.next();
        found.put(key, all.optString(key));
      }
    } catch (JSONException e) {
      found.clear();
    }
    return found;
  }

  void reload() {
    words = read();
  }

  Map<String, String> all() {
    return words;
  }

  void put(String word, String spoken) {
    Map<String, String> changed = empty();
    changed.putAll(words);
    changed.remove(word);
    changed.put(word, spoken);
    save(changed);
  }

  void remove(String word) {
    Map<String, String> changed = empty();
    changed.putAll(words);
    changed.remove(word);
    save(changed);
  }

  private void save(Map<String, String> changed) {
    words = changed;
    stored.edit().putString(WORDS, new JSONObject(changed).toString()).apply();
  }

  /** While the user changes the words, he must hear them as they are. */
  void pause(boolean on) {
    paused = on;
  }

  String apply(String text) {
    Map<String, String> now = words;
    return paused || now.isEmpty() ? text : apply(text, now);
  }

  /**
   * Goes through the text once, so that a word which is put in is not replaced again. The longest
   * word that begins at a place counts.
   */
  static String apply(String text, Map<String, String> words) {
    String lower = text.toLowerCase(Locale.ROOT);
    if (lower.length() != text.length()) {
      return text;
    }
    StringBuilder result = null;
    int copied = 0;
    int place = 0;
    while (place < text.length()) {
      String best = null;
      if (place == 0 || !isLetter(text, place - 1) || !isLetter(text, place)) {
        for (String word : words.keySet()) {
          int end = place + word.length();
          if (!word.isEmpty() && (best == null || word.length() > best.length())
              && lower.startsWith(word.toLowerCase(Locale.ROOT), place)
              && (end == text.length() || !isLetter(text, end) || !isLetter(text, end - 1))) {
            best = word;
          }
        }
      }
      if (best == null) {
        place++;
        continue;
      }
      if (result == null) {
        result = new StringBuilder(text.length() + 32);
      }
      result.append(text, copied, place).append(words.get(best));
      place += best.length();
      copied = place;
    }
    return result == null ? text : result.append(text, copied, text.length()).toString();
  }

  private static boolean isLetter(String text, int place) {
    char c = text.charAt(place);
    return Character.isLetterOrDigit(c) || Character.getType(c) == Character.NON_SPACING_MARK;
  }
}
