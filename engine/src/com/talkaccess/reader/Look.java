/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

/** Small questions about the screen that need nothing but the item itself. */
final class Look {

  private Look() {}

  /** The item that lies on top at this place. */
  static AccessibilityNodeInfo itemAt(AccessibilityNodeInfo node, int x, int y, int depth) {
    Rect place = new Rect();
    node.getBoundsInScreen(place);
    if (!place.contains(x, y) || !Nodes.isVisible(node) || depth > 60) {
      return null;
    }
    for (int i = node.getChildCount() - 1; i >= 0; i--) {
      AccessibilityNodeInfo child = node.getChild(i);
      AccessibilityNodeInfo item = child == null ? null : itemAt(child, x, y, depth + 1);
      if (item != null) {
        return item;
      }
    }
    return Nodes.isStop(node) ? node : null;
  }

  static String join(AccessibilityEvent event) {
    StringBuilder text = new StringBuilder();
    for (CharSequence part : event.getText()) {
      String clean = Nodes.clean(part);
      if (!clean.isEmpty()) {
        text.append(text.length() > 0 ? ", " : "").append(clean);
      }
    }
    return text.length() > 0 ? text.toString() : Nodes.clean(event.getContentDescription());
  }

  static int soundOf(String window) {
    return window.contains("Dialog") ? Sounds.DIALOG
        : window.contains("Popup") || window.contains("Menu") ? Sounds.POPUP : Sounds.WINDOW;
  }

  static boolean isOpening(AccessibilityNodeInfo item) {
    return !Nodes.isActionable(item) && Order.next(item, true, Nodes::isStop) == null;
  }

  static boolean isIncomplete(AccessibilityNodeInfo item) {
    if (item.getChildCount() == 0) {
      return false;
    }
    AccessibilityNodeInfo list = listAround(item);
    if (list == null || !Nodes.isCut(item, list)) {
      return false;
    }
    for (int i = 0; i < item.getChildCount() && i < 8; i++) {
      AccessibilityNodeInfo child = item.getChild(i);
      if (child != null && !Nodes.isVisible(child) && !Nodes.ownText(child).isEmpty()) {
        return true;
      }
    }
    return Nodes.name(item).isEmpty();
  }

  /** A list on the screen in which the reader finds nothing at all. */
  static boolean isEmptyList(AccessibilityNodeInfo list, AccessibilityNodeInfo from) {
    return Nodes.isVisible(list) && !list.equals(from) && !Order.isInside(from, list)
        && Order.edge(list, true, Nodes::isStop) == null;
  }

  static AccessibilityNodeInfo listAround(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo list = item.getParent();
    while (list != null && !list.isScrollable()) {
      list = list.getParent();
    }
    return list;
  }

  /** The first or the last item of this kind on the screen, or null. */
  static AccessibilityNodeInfo start(
      AccessibilityNodeInfo root, boolean first, Nodes.Filter filter) {
    return root == null ? null : Order.edge(root, first, filter);
  }

  /** Moves the list of the item back to its beginning, or on to its end. */
  static void toOtherEnd(AccessibilityNodeInfo from, boolean forward) {
    AccessibilityNodeInfo list = Nodes.scrollable(from, !forward);
    int action =
        forward
            ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
    long end = android.os.SystemClock.uptimeMillis() + 3000;
    while (list != null && android.os.SystemClock.uptimeMillis() < end
        && list.performAction(action)) {
      android.os.SystemClock.sleep(120);
      if (!list.refresh() || !list.equals(Nodes.scrollable(list, !forward))) {
        return;
      }
    }
  }

  /** Whether the screen has such an item besides this one. */
  static boolean hasOther(
      AccessibilityNodeInfo root, AccessibilityNodeInfo item, Nodes.Filter filter) {
    return root == null
        || Order.edge(root, true, node -> !node.equals(item) && filter.accepts(node)) != null;
  }

  /** How long a list may move on by itself before the reader says that there is nothing. */
  static final class Way {
    private static final long LONGEST_MS = 3500;
    private final java.util.Set<String> seen = new java.util.HashSet<>();
    private final long start = android.os.SystemClock.uptimeMillis();

    private boolean moved;

    /** False when the list shows again what it has shown already, or when it takes too long. */
    boolean goesOn(AccessibilityNodeInfo list, boolean forward) {
      if (!moved) {
        // Nearly always one movement is enough, and that one must not wait.
        moved = true;
        return true;
      }
      boolean fresh = seen.add(sight(list, forward) + sight(list, !forward));
      return fresh && android.os.SystemClock.uptimeMillis() - start < LONGEST_MS;
    }
  }

  /** The first row and its place. */
  static String sight(AccessibilityNodeInfo list, boolean forward) {
    AccessibilityNodeInfo row = Order.edge(list, forward, Nodes::isStop);
    if (row == null) {
      return "";
    }
    Rect place = new Rect();
    row.getBoundsInScreen(place);
    return Nodes.name(row) + place.toShortString();
  }

  static void changeVolume(Context service, Speaker speaker, boolean more) {
    AudioManager audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
    int stream =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? AudioManager.STREAM_ACCESSIBILITY : AudioManager.STREAM_MUSIC;
    audio.adjustStreamVolume(
        stream, more ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
    int percent = 100 * audio.getStreamVolume(stream) / Math.max(1, audio.getStreamMaxVolume(stream));
    speaker.say(service.getString(R.string.percent, percent), true);
  }

  /** The first thing in the small bar with the time and the battery, or null. */
  static AccessibilityNodeInfo statusBar(AccessibilityService service) {
    for (AccessibilityWindowInfo window : service.getWindows()) {
      AccessibilityNodeInfo root =
          window.getType() == AccessibilityWindowInfo.TYPE_SYSTEM ? window.getRoot() : null;
      if (root != null && Apps.isStatusBar(root)) {
        AccessibilityNodeInfo item = Order.edge(root, true, Nodes::isStop);
        if (item != null) {
          return item;
        }
      }
    }
    return null;
  }

  /** A key with this name on any window, such as the numbers of the lock screen, or null. */
  static AccessibilityNodeInfo key(AccessibilityService service, String name) {
    for (AccessibilityWindowInfo window : service.getWindows()) {
      AccessibilityNodeInfo root = window.getRoot();
      AccessibilityNodeInfo key =
          root == null ? null : Order.edge(root, true, node -> isKey(node, name));
      if (key != null) {
        return key;
      }
    }
    return null;
  }

  private static boolean isKey(AccessibilityNodeInfo node, String wanted) {
    if (!node.isClickable() || !Nodes.isVisible(node)) {
      return false;
    }
    if (wanted == null) {
      String id = String.valueOf(node.getViewIdResourceName()).toLowerCase(java.util.Locale.ROOT);
      String said = Nodes.name(node);
      return id.contains("delete") || id.contains("backspace") || said.equalsIgnoreCase("delete")
          || said.equalsIgnoreCase("backspace") || said.startsWith("\u062d\u0630\u0641");
    }
    String name = Nodes.name(node);
    return name.startsWith(wanted)
        && (name.length() == wanted.length()
            || !Character.isLetterOrDigit(name.charAt(wanted.length())));
  }

  /** Where the item is in its list, and in which app. In a text also what is selected. */
  static void sayWhere(
      Context service, Speaker speaker, AccessibilityNodeInfo item, String app, Typing typing) {
    String row = item == null ? "" : Nodes.row(service, item);
    String text = row.isEmpty() ? app : row + ", " + app;
    String cursor = item != null && item.isEditable() ? typing.edits.describe(item) : "";
    text = cursor.isEmpty() ? text : cursor + ", " + text;
    speaker.say(text.isEmpty() ? service.getString(R.string.no_text) : text, true);
  }

  /** A button or a picture often waits for a real finger, like the one that records a message. */
  static boolean wantsFinger(AccessibilityNodeInfo item) {
    int kind = Sounds.of(item);
    if (!offers(item, true)) {
      // A row around it may know what holding means. Otherwise the finger is passed on anyway.
      return false;
    }
    return kind == Sounds.BUTTON || kind == Sounds.IMAGE || kind == Sounds.LINK
        || kind == Sounds.SLIDER;
  }

  /** Since Android 12 the system shows the picture of an app while it opens. */
  static boolean isPictureOfApp(AccessibilityEvent event) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
      return false;
    }
    AccessibilityNodeInfo source = event.getSource();
    if (source == null) {
      // The picture has gone already, or it cannot be reached yet.
      return "android.widget.FrameLayout".contentEquals(String.valueOf(event.getClassName()));
    }
    AccessibilityNodeInfo item = Order.edge(source, true, Nodes::isStop);
    return item != null && isOpening(item) && Nodes.name(item).equals(join(event));
  }

  /** The status bar tells about itself while the user works in an app. */
  static boolean isBehind(AccessibilityService service, int id) {
    for (AccessibilityWindowInfo window : service.getWindows()) {
      if (window.getId() == id) {
        return window.getType() == AccessibilityWindowInfo.TYPE_SYSTEM
            && !window.isActive() && !window.isFocused();
      }
    }
    return false;
  }

  /** Some apps only name the action and forget to say that the item can be pressed. */
  static boolean offers(AccessibilityNodeInfo node, boolean isLong) {
    return (isLong ? node.isLongClickable() : node.isClickable())
        || node.getActionList().contains(
            isLong
                ? AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK
                : AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
  }

  /** Where a link leads, when the browser tells it. */
  static String target(AccessibilityNodeInfo link) {
    CharSequence target = link.getExtras().getCharSequence("AccessibilityNodeInfo.targetUrl");
    return target == null ? "" : target.toString();
  }

  /** A box to search in: its name, its hint or its id says so. */
  static boolean isSearch(AccessibilityNodeInfo node) {
    if (!node.isEditable()) {
      return false;
    }
    String text = (Nodes.name(node) + " " + node.getViewIdResourceName() + " "
        + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? node.getHintText() : "")
        + " " + node.getExtras().getCharSequence("AccessibilityNodeInfo.roleDescription"))
        .toLowerCase(java.util.Locale.ROOT);
    return text.contains("search") || text.contains("\u0628\u062d\u062b");
  }

  /** A window that is only a view, not a screen or a dialog of an app. */
  static boolean isSmall(AccessibilityEvent event) {
    String type = String.valueOf(event.getClassName());
    return type.startsWith("android.widget.") || type.startsWith("android.view.");
  }
}
