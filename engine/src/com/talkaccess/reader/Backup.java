/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Iterator;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Everything that the user has chosen, as one text, to keep it or to take it to another phone. */
final class Backup {

  /** The copied texts are private and stay on the phone. */
  private static final String[] NAMES = {"settings", "words", "labels", "gestures", "keys", "marks"};

  private static final String MARK = "talkaccess_backup";

  private Backup() {}

  static String write(Context context) {
    try {
      JSONObject all = new JSONObject().put(MARK, 1);
      for (String name : NAMES) {
        JSONObject part = new JSONObject();
        for (Map.Entry<String, ?> entry : Store.settings(context, name).getAll().entrySet()) {
          Object value = entry.getValue();
          if (value instanceof String || value instanceof Boolean || value instanceof Integer) {
            part.put(entry.getKey(), value);
          }
        }
        all.put(name, part);
      }
      return all.toString(1);
    } catch (JSONException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Returns false, and changes nothing, when the text is not a backup. */
  static boolean read(Context context, String text) {
    JSONObject all;
    try {
      all = new JSONObject(text);
    } catch (JSONException e) {
      return false;
    }
    if (!all.has(MARK)) {
      return false;
    }
    for (String name : NAMES) {
      JSONObject part = all.optJSONObject(name);
      if (part == null) {
        continue;
      }
      SharedPreferences.Editor editor = Store.settings(context, name).edit().clear();
      for (Iterator<String> keys = part.keys(); keys.hasNext(); ) {
        String key = keys.next();
        Object value = part.opt(key);
        if (value instanceof Boolean) {
          editor.putBoolean(key, (Boolean) value);
        } else if (value instanceof Integer) {
          editor.putInt(key, (Integer) value);
        } else if (value instanceof String) {
          editor.putString(key, (String) value);
        }
      }
      editor.commit();
    }
    Settings.get(context).reload();
    Words.get(context).reload();
    Labels.load(context);
    Schemes.get(context).reload();
    return true;
  }
}
