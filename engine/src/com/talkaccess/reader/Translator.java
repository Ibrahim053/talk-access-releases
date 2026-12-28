/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Translates with the free service MyMemory, which takes texts of 500 bytes. Nothing is sent before
 * the user has agreed to it, and only the text for which he asks.
 */
final class Translator {

  interface Listener {
    /**
     * @param text the translation, or null when it did not work
     * @param error why it did not work
     */
    void onText(String text, String error);
  }

  private static final String ADDRESS = "https://api.mymemory.translated.net/get?q=";
  private static final int MOST_BYTES = 480;
  private static final int MOST_PARTS = 8;

  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService worker = Executors.newSingleThreadExecutor();

  void translate(String text, Listener listener) {
    String from = languageOf(text);
    String own = Locale.getDefault().getLanguage();
    // Arabic goes to English. Everything else goes to the language of the phone.
    String to = from.equals("ar") ? "en" : own.equals(from) ? "ar" : own;
    worker.execute(
        () -> {
          String result = null;
          String error = "";
          try {
            StringBuilder all = new StringBuilder();
            for (String part : split(text)) {
              all.append(all.length() == 0 ? "" : " ").append(ask(part, from, to));
            }
            result = all.toString();
          } catch (IOException | JSONException | RuntimeException e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
          }
          String done = result;
          String problem = error;
          main.post(() -> listener.onText(done, problem));
        });
  }

  void close() {
    worker.shutdownNow();
    main.removeCallbacksAndMessages(null);
  }

  private static String ask(String text, String from, String to)
      throws IOException, JSONException {
    JSONObject answer =
        new JSONObject(
            Updater.read(ADDRESS + Uri.encode(text) + "&langpair=" + Uri.encode(from + "|" + to)));
    int status = answer.optInt("responseStatus", 200);
    if (status != 200) {
      throw new IOException(
          status == 429 ? "MyMemory: 429" : answer.optString("responseDetails", "" + status));
    }
    return answer.getJSONObject("responseData").getString("translatedText");
  }

  /** Parts that are short enough for the service, cut between words. */
  static List<String> split(String text) {
    List<String> parts = new ArrayList<>();
    StringBuilder part = new StringBuilder();
    int size = 0;
    for (String word : text.trim().split("\\s+")) {
      int bytes = word.getBytes(java.nio.charset.Charset.forName("UTF-8")).length;
      if (bytes > MOST_BYTES) {
        // Not a word but a long address, which has no translation.
        continue;
      }
      if (size + bytes + 1 > MOST_BYTES) {
        parts.add(part.toString());
        part.setLength(0);
        size = 0;
      }
      if (parts.size() >= MOST_PARTS) {
        return parts;
      }
      part.append(part.length() == 0 ? "" : " ").append(word);
      size += bytes + 1;
    }
    if (part.length() > 0) {
      parts.add(part.toString());
    }
    return parts;
  }

  /** Goes by the letters, which is enough to choose the direction. */
  static String languageOf(String text) {
    int arabic = 0;
    int latin = 0;
    boolean chinese = false;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c >= '\u3040' && c <= '\u30FF') {
        return "ja";
      } else if (c >= '\uAC00' && c <= '\uD7A3') {
        return "ko";
      } else if (c >= '\u0400' && c <= '\u04FF') {
        return "ru";
      } else if (c >= '\u0900' && c <= '\u097F') {
        return "hi";
      } else if (c >= '\u4E00' && c <= '\u9FFF') {
        chinese = true;
      } else if (c >= '\u0600' && c <= '\u06FF') {
        arabic++;
      } else if (Character.isLetter(c)) {
        latin++;
      }
    }
    return chinese ? "zh-CN" : arabic > 0 && arabic * 2 >= latin ? "ar" : "en";
  }
}
