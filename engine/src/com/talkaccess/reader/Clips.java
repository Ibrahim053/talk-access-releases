/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

/** The texts that were copied, and the favorite texts. They stay on the phone. */
final class Clips {

  static final String RECENT = "recent";
  static final String FAVORITES = "favorites";

  private static final int MOST = 50;
  private static final int LONGEST = 20000;

  private static Clips instance;

  private final ClipboardManager board;
  private final Context context;

  /** Null until the first unlock, because copied texts can be private. */
  private SharedPreferences stored;

  private Clips(Context context) {
    board = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    this.context = context;
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
      // Since Android 10 only the app in front may read, so there the menu reads when it opens.
      board.addPrimaryClipChangedListener(this::readBoard);
    }
  }

  static synchronized Clips get(Context context) {
    if (instance == null) {
      instance = new Clips(context.getApplicationContext());
    }
    return instance;
  }

  /** Copies the text and keeps it. Returns false when there is nothing to copy. */
  synchronized boolean copy(String text) {
    if (text == null || text.isEmpty()) {
      return false;
    }
    try {
      board.setPrimaryClip(ClipData.newPlainText(null, text));
    } catch (RuntimeException e) {
      // Android refuses a text that is far too long.
      return false;
    }
    add(RECENT, text);
    return true;
  }

  /** Adds the text to the last copied one, on a line of its own. */
  synchronized boolean append(String text) {
    List<String> recent = list(RECENT);
    if (text == null || text.isEmpty() || recent.isEmpty()) {
      return copy(text);
    }
    String joined = recent.get(0) + "\n" + text;
    if (joined.length() <= LONGEST) {
      // A longer text is not kept, so the old one stays then.
      remove(RECENT, recent.get(0));
    }
    return copy(joined);
  }

  /** Keeps what another app has copied. Android refuses this while another app is in front. */
  synchronized void readBoard() {
    try {
      ClipData clip = board.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0 || isSecret(clip.getDescription())) {
        return;
      }
      CharSequence text = clip.getItemAt(0).getText();
      if (text != null && text.length() > 0) {
        add(RECENT, text.toString());
      }
    } catch (RuntimeException e) {
      // It cannot be read now.
    }
  }

  /** Apps for passwords mark their texts. These are never kept. */
  private static boolean isSecret(ClipDescription description) {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
        && description != null
        && description.getExtras() != null
        && description.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false);
  }

  synchronized void add(String list, String text) {
    if (text.length() > LONGEST) {
      return;
    }
    List<String> texts = list(list);
    texts.remove(text);
    texts.add(0, text);
    while (list.equals(RECENT) && texts.size() > MOST) {
      texts.remove(texts.size() - 1);
    }
    save(list, texts);
  }

  synchronized void remove(String list, String text) {
    List<String> texts = list(list);
    texts.remove(text);
    save(list, texts);
  }

  private boolean isOpen() {
    if (stored == null && Store.isUnlocked(context)) {
      stored = context.getSharedPreferences("clips", Context.MODE_PRIVATE);
    }
    return stored != null;
  }

  synchronized void clear(String list) {
    if (isOpen()) {
      stored.edit().remove(list).apply();
    }
  }

  synchronized List<String> list(String list) {
    List<String> texts = new ArrayList<>();
    if (!isOpen()) {
      return texts;
    }
    try {
      JSONArray saved = new JSONArray(stored.getString(list, "[]"));
      for (int i = 0; i < saved.length(); i++) {
        texts.add(saved.getString(i));
      }
    } catch (JSONException e) {
      clear(list);
    }
    return texts;
  }

  private void save(String list, List<String> texts) {
    if (!isOpen()) {
      return;
    }
    stored.edit().putString(list, new JSONArray(texts).toString()).apply();
  }
}
