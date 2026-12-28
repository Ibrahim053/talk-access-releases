/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.content.Context;
import android.content.SharedPreferences;

/** Values that extensions keep between runs. */
public final class SharedData {

  private static final String NAME = "extension_data";

  private SharedData() {}

  public static Object get(Context context, String key, Object other) {
    SharedPreferences data = context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    Object value = data.getAll().get(key);
    if (value instanceof String && ((String) value).startsWith("n:")) {
      return Double.valueOf(((String) value).substring(2));
    } else if (value instanceof String) {
      return ((String) value).substring(2);
    }
    return value == null ? other : value;
  }

  public static boolean set(Context context, String key, Object value) {
    SharedPreferences.Editor editor =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit();
    if (value == null) {
      editor.remove(key);
    } else if (value instanceof Boolean) {
      editor.putBoolean(key, (Boolean) value);
    } else if (value instanceof Number) {
      editor.putString(key, "n:" + ((Number) value).doubleValue());
    } else {
      editor.putString(key, "s:" + value);
    }
    return editor.commit();
  }
}
