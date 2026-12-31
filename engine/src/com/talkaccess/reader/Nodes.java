/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;

/** What an item of the screen is, and which item comes next. Used on the thread of the engine. */
final class Nodes {

  private static final int MAX_PARTS = 40;
  private static final int MAX_DEPTH = 60;

  interface Filter {
    boolean accepts(AccessibilityNodeInfo node);
  }

  private Nodes() {}

  // ---------------------------------------------------------------- properties

  /**
   * Android 5.0 sometimes says that everything in the window in front is hidden. Then the places of
   * the items tell which ones can be seen.
   */
  static volatile boolean goByPlace;

  static boolean isVisible(AccessibilityNodeInfo node) {
    return node.isVisibleToUser() || goByPlace && hasPlace(node);
  }

  private static boolean hasPlace(AccessibilityNodeInfo node) {
    Rect place = new Rect();
    node.getBoundsInScreen(place);
    android.util.DisplayMetrics screen =
        android.content.res.Resources.getSystem().getDisplayMetrics();
    return place.width() > 0 && place.height() > 0
        && place.intersects(0, 0, screen.widthPixels, screen.heightPixels);
  }

  private static String className(AccessibilityNodeInfo node) {
    CharSequence name = node.getClassName();
    return name == null ? "" : name.toString();
  }

  private static Bundle extras(AccessibilityNodeInfo node) {
    return node.getExtras();
  }

  static boolean isWeb(AccessibilityNodeInfo node) {
    return extras(node).containsKey("AccessibilityNodeInfo.chromeRole");
  }

  static String ownText(AccessibilityNodeInfo node) {
    if (!node.isEditable()) {
      String label = clean(node.getContentDescription());
      if (!label.isEmpty()) {
        return label;
      }
    }
    return clean(node.getText());
  }

  static String clean(CharSequence text) {
    if (text == null) {
      return "";
    }
    // Symbol fonts use private characters, and some apps add marks that only change the direction.
    StringBuilder result = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c >= '\uE000' && c <= '\uF8FF' || c == '\u200E' || c == '\u200F'
          || c >= '\u202A' && c <= '\u202E' || c >= '\u2066' && c <= '\u2069' || c == '\uFFFC') {
        continue;
      }
      result.append(c);
    }
    return result.toString().trim();
  }

  static boolean isActionable(AccessibilityNodeInfo node) {
    if (node.isClickable() || node.isLongClickable() || node.isCheckable() || node.isEditable()) {
      return true;
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && node.isScreenReaderFocusable()) {
      return true;
    }
    // Lists and pages take the input focus, but nobody works with them as one item.
    return node.isFocusable() && !isList(node) && !className(node).endsWith("WebView");
  }

  /** Also when all of it fits on the screen, so that nothing can be scrolled. */
  static boolean isList(AccessibilityNodeInfo node) {
    String name = className(node);
    return node.isScrollable() || node.getCollectionInfo() != null || name.endsWith("ScrollView")
        || name.endsWith("RecyclerView") || name.endsWith("ListView");
  }

  static boolean isHeading(AccessibilityNodeInfo node) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && node.isHeading()) {
      return true;
    }
    AccessibilityNodeInfo.CollectionItemInfo item = node.getCollectionItemInfo();
    // Before Android 7 every row of a list says that it is a heading.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && item != null && item.isHeading()) {
      return true;
    }
    String role = String.valueOf(extras(node).get("AccessibilityNodeInfo.chromeRole"));
    return role.equals("heading");
  }

  static boolean isLink(AccessibilityNodeInfo node) {
    if (String.valueOf(extras(node).get("AccessibilityNodeInfo.chromeRole")).equals("link")) {
      return true;
    }
    CharSequence text = node.getText();
    return text instanceof Spanned
        && ((Spanned) text).getSpans(0, text.length(), ClickableSpan.class).length > 0;
  }

  /** Whether the reader stops at this item. */
  static boolean isStop(AccessibilityNodeInfo node) {
    if (!isVisible(node)) {
      return false;
    }
    boolean named = !ownText(node).isEmpty();
    if (isActionable(node)) {
      return named || node.isCheckable() || node.isEditable() || node.getChildCount() == 0
          || hasSpokenPart(node) || !hasActionablePart(node, 0);
    }
    if (named || node.getRangeInfo() != null) {
      return !isPartOfItem(node);
    }
    return false;
  }

  /** The text of a button or a list row is spoken with it, so it is not an item of its own. */
  private static boolean isPartOfItem(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo parent = node.getParent();
    for (int depth = 0; parent != null && depth < MAX_DEPTH; depth++) {
      if (isActionable(parent) && isVisible(parent)) {
        return true;
      }
      parent = parent.getParent();
    }
    return false;
  }

  private static boolean hasSpokenPart(AccessibilityNodeInfo node) {
    StringBuilder text = new StringBuilder();
    addParts(node, text, new int[1], 0);
    return text.length() > 0;
  }

  private static boolean hasActionablePart(AccessibilityNodeInfo node, int depth) {
    for (int i = 0; i < node.getChildCount() && depth < 12; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child != null
          && isVisible(child)
          && (isActionable(child) || hasActionablePart(child, depth + 1))) {
        return true;
      }
    }
    return false;
  }

  // ---------------------------------------------------------------- text

  private static void addParts(
      AccessibilityNodeInfo node, StringBuilder text, int[] parts, int depth) {
    for (int i = 0; i < node.getChildCount() && parts[0] < MAX_PARTS && depth < 20; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child == null || !isVisible(child) || isActionable(child)) {
        continue;
      }
      String own = ownText(child);
      if (own.isEmpty()) {
        addParts(child, text, parts, depth + 1);
      } else {
        parts[0]++;
        if (text.length() > 0) {
          text.append(", ");
        }
        text.append(own);
      }
    }
  }

  /** The name of the item without its state. */
  static String name(AccessibilityNodeInfo node) {
    return Labels.find(node, givenName(node));
  }

  /** The name that the app gives, or an empty text. */
  static String givenName(AccessibilityNodeInfo node) {
    String text = ownText(node);
    if (!text.isEmpty()) {
      return text;
    }
    if (node.isEditable()) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        text = clean(node.getHintText());
      }
    } else {
      StringBuilder parts = new StringBuilder();
      addParts(node, parts, new int[1], 0);
      text = parts.toString();
    }
    if (text.isEmpty()) {
      AccessibilityNodeInfo label = node.getLabeledBy();
      text = label == null ? "" : ownText(label);
    }
    return text;
  }

  static String describe(Context context, AccessibilityNodeInfo node) {
    StringBuilder text = new StringBuilder();
    Settings settings = Settings.get(context);
    String name = Marks.name(context, name(node), settings.marks);
    String role = settings.kinds || node.isEditable() ? role(context, node) : "";
    if (node.isPassword() && !ownText(node).isEmpty()) {
      // The kind says that it is a password. Which one it is, only its label knows.
      add(text, passwordLabel(node));
      if (!node.isEditable()) {
        add(text, context.getString(R.string.password));
      }
    } else if (!name.isEmpty()) {
      add(text, name);
    } else if (!node.isEditable() && node.getRangeInfo() == null) {
      add(text, context.getString(R.string.unlabelled));
      String id = node.getViewIdResourceName();
      if (id != null) {
        add(text, id.substring(id.indexOf('/') + 1).replace('_', ' '));
      }
    }
    add(text, state(context, node));
    add(text, role);
    if (node.isEditable() && ownText(node).isEmpty()) {
      add(text, context.getString(R.string.empty));
    }
    if (settings.rows) {
      add(text, row(context, node));
    }
    if (settings.hints) {
      add(text, hint(context, node));
    }
    return text.toString();
  }

  private static String passwordLabel(AccessibilityNodeInfo node) {
    String text =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? clean(node.getHintText()) : "";
    AccessibilityNodeInfo label = text.isEmpty() ? node.getLabeledBy() : null;
    return label == null ? text : ownText(label);
  }

  /** Like "3 of 20" in a list. */
  static String row(Context context, AccessibilityNodeInfo node) {
    AccessibilityNodeInfo.CollectionItemInfo item = null;
    AccessibilityNodeInfo part = node;
    for (int depth = 0; part != null && depth < 8; depth++) {
      AccessibilityNodeInfo.CollectionInfo list = part.getCollectionInfo();
      if (item != null && list != null) {
        boolean plain = list.getColumnCount() <= 1 && list.getRowCount() > 1;
        return plain && item.getRowIndex() >= 0 && item.getRowIndex() < list.getRowCount()
            ? context.getString(R.string.row_of, item.getRowIndex() + 1, list.getRowCount())
            : "";
      }
      if (item == null) {
        item = part.getCollectionItemInfo();
      }
      part = part.getParent();
    }
    return "";
  }

  private static String hint(Context context, AccessibilityNodeInfo node) {
    if (!node.isEnabled()) {
      return "";
    }
    int text = 0;
    if (Actions.isSlider(node)) {
      text = R.string.hint_slider;
    } else if (node.isEditable()) {
      text = R.string.hint_edit;
    } else if (node.isClickable()) {
      text = node.isLongClickable() ? R.string.hint_long : R.string.hint_press;
    }
    return text == 0 ? "" : context.getString(text);
  }

  private static void add(StringBuilder text, String part) {
    if (!part.isEmpty()) {
      if (text.length() > 0) {
        text.append(", ");
      }
      text.append(part);
    }
  }

  static String state(Context context, AccessibilityNodeInfo node) {
    StringBuilder text = new StringBuilder();
    String given =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? clean(node.getStateDescription()) : "";
    if (!given.isEmpty()) {
      add(text, given);
    } else if (node.isCheckable()) {
      String name = className(node);
      boolean isSwitch = name.endsWith("Switch") || name.endsWith("ToggleButton");
      int on = isSwitch ? R.string.on : R.string.checked;
      int off = isSwitch ? R.string.off : R.string.unchecked;
      add(text, context.getString(node.isChecked() ? on : off));
    }
    AccessibilityNodeInfo.RangeInfo range = node.getRangeInfo();
    if (given.isEmpty() && range != null && range.getMax() > range.getMin()) {
      float part = (range.getCurrent() - range.getMin()) / (range.getMax() - range.getMin());
      add(text, context.getString(R.string.percent, Math.round(100 * part)));
    }
    if (node.isSelected()) {
      add(text, context.getString(R.string.selected));
    }
    List<AccessibilityNodeInfo.AccessibilityAction> actions = node.getActionList();
    if (actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND)) {
      add(text, context.getString(R.string.collapsed));
    } else if (actions.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE)) {
      add(text, context.getString(R.string.expanded));
    }
    if (!node.isEnabled()) {
      add(text, context.getString(R.string.disabled));
    }
    CharSequence error = node.getError();
    if (error != null) {
      add(text, clean(error));
    }
    return text.toString();
  }

  private static String role(Context context, AccessibilityNodeInfo node) {
    CharSequence given = extras(node).getCharSequence("AccessibilityNodeInfo.roleDescription");
    if (given != null && given.length() > 0) {
      return clean(given);
    }
    int text = kind(node);
    if (text == 0) {
      return isHeading(node) ? context.getString(R.string.heading) : "";
    }
    return context.getString(text);
  }

  /** The sound that belongs to the kind of the item. */
  static int sound(AccessibilityNodeInfo node) {
    int kind = kind(node);
    if (kind == R.string.edit || kind == R.string.password) {
      return Sounds.EDIT;
    } else if (kind == R.string.switch_) {
      return Sounds.TOGGLE;
    } else if (kind == R.string.checkbox) {
      return Sounds.CHECKBOX;
    } else if (kind == R.string.radio) {
      return Sounds.RADIO;
    } else if (kind == R.string.slider) {
      return Sounds.SLIDER;
    } else if (kind == R.string.dropdown) {
      return Sounds.DROPDOWN;
    } else if (kind == R.string.button) {
      return Sounds.BUTTON;
    } else if (kind == R.string.tab) {
      return Sounds.TAB;
    } else if (kind == R.string.link) {
      return Sounds.LINK;
    } else if (kind == R.string.image) {
      return Sounds.IMAGE;
    } else if (isHeading(node)) {
      return Sounds.HEADING;
    }
    return node.isClickable() ? Sounds.ROW : Sounds.TEXT;
  }

  /** The word for the kind of the item, or 0. */
  private static int kind(AccessibilityNodeInfo node) {
    int text = 0;
    String name = className(node);
    if (node.isEditable()) {
      text = node.isPassword() ? R.string.password : R.string.edit;
    } else if (name.endsWith("Switch") || name.endsWith("ToggleButton")) {
      text = R.string.switch_;
    } else if (name.endsWith("CheckBox")) {
      text = R.string.checkbox;
    } else if (name.endsWith("RadioButton")) {
      text = R.string.radio;
    } else if (name.endsWith("SeekBar")) {
      text = R.string.slider;
    } else if (name.endsWith("ProgressBar")) {
      text = R.string.progress;
    } else if (name.endsWith("Spinner")) {
      text = R.string.dropdown;
    } else if (name.endsWith("Button")) {
      text = R.string.button;
    } else if (name.endsWith("ActionBar$Tab") || name.endsWith("TabWidget")) {
      text = R.string.tab;
    } else if (isLink(node)) {
      text = R.string.link;
    } else if (name.endsWith("ImageView") && !node.isClickable()) {
      text = R.string.image;
    }
    return text;
  }

  // ---------------------------------------------------------------- places

  /** The item itself, or the item that it belongs to. */
  static AccessibilityNodeInfo stopFor(AccessibilityNodeInfo touched) {
    AccessibilityNodeInfo node = touched;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      if (isStop(node)) {
        return node;
      }
      node = node.getParent();
    }
    return null;
  }

  /** The list around the item that can still move in this direction. */
  static AccessibilityNodeInfo scrollable(AccessibilityNodeInfo from, boolean forward) {
    AccessibilityNodeInfo.AccessibilityAction action =
        forward
            ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;
    AccessibilityNodeInfo node = from;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      // A slider also scrolls, but that changes its value.
      if (node.isScrollable()
          && node.getRangeInfo() == null
          && node.getActionList().contains(action)) {
        return node;
      }
      node = node.getParent();
    }
    return null;
  }

  static boolean isCut(AccessibilityNodeInfo node, AccessibilityNodeInfo list) {
    Rect item = new Rect();
    Rect around = new Rect();
    node.getBoundsInScreen(item);
    list.getBoundsInScreen(around);
    return item.top <= around.top || item.bottom >= around.bottom;
  }
}
