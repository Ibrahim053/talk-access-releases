/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The names that the user gives to buttons whose app has given them no name, or a wrong one. */
final class Labels {

  private static final int MAX_DEPTH = 40;

  /** Between the parts of a key. It is never in the name of an app or of a view. */
  private static final char CUT = '\n';

  /** Replaced as a whole with each change, so that the engine never waits. */
  private static volatile Map<String, String> labels = new HashMap<>();

  /** Most apps have no such names, and then looking for one costs nothing. */
  private static volatile Set<String> apps = new HashSet<>();

  private Labels() {}

  private static SharedPreferences stored(Context context) {
    return Store.settings(context, "labels");
  }

  static synchronized void load(Context context) {
    Map<String, String> found = new HashMap<>();
    Set<String> names = new HashSet<>();
    for (Map.Entry<String, ?> label : stored(context).getAll().entrySet()) {
      found.put(label.getKey(), String.valueOf(label.getValue()));
      names.add(label.getKey().substring(0, Math.max(0, label.getKey().indexOf(CUT))));
    }
    labels = found;
    apps = names;
  }

  /** An empty text takes the name away. */
  static void save(Context context, String key, String label) {
    SharedPreferences.Editor editor = stored(context).edit();
    if (label.isEmpty()) {
      editor.remove(key);
    } else {
      editor.putString(key, label);
    }
    editor.apply();
    load(context);
  }

  static String get(String key) {
    String label = labels.get(key);
    return label == null ? "" : label;
  }

  /** Returns the name of the user for the item, or else the text that its app gives. */
  static String find(AccessibilityNodeInfo node, String text) {
    String label = chosen(node, text);
    return !label.isEmpty() || node.isEditable() ? label : Names.find(node);
  }

  private static String chosen(AccessibilityNodeInfo node, String text) {
    if (apps.isEmpty() || node.isEditable()
        || !apps.contains(String.valueOf(node.getPackageName()))) {
      return text;
    }
    String label = labels.get(key(node, text));
    return label == null ? text : label;
  }

  /**
   * The rows of a list have the same view name, so the text of the app is a part of the key: a name
   * for one row must not change the others.
   */
  static String key(AccessibilityNodeInfo node, String text) {
    String view = node.getViewIdResourceName();
    if (view == null || view.isEmpty()) {
      view = path(node);
    }
    return String.valueOf(node.getPackageName()) + CUT + view + CUT + text;
  }

  /** Where the item stands among the views, for apps that give their views no names. */
  private static String path(AccessibilityNodeInfo item) {
    StringBuilder path = new StringBuilder();
    AccessibilityNodeInfo node = item;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      path.append(node.getClassName());
      AccessibilityNodeInfo parent = node.getParent();
      if (parent != null) {
        for (int i = 0; i < parent.getChildCount(); i++) {
          if (node.equals(parent.getChild(i))) {
            path.append(i);
            break;
          }
        }
      }
      path.append('/');
      node = parent;
    }
    return path.toString();
  }
}
