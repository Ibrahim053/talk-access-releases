/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.accessibilityservice.AccessibilityService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds items on the screen by their text, id or place. */
final class NodeFinder {

  private static final int MAX_NODES = 5000;

  private NodeFinder() {}

  static AccessibilityNodeInfo activeRoot(AccessibilityService service) {
    try {
      return service.getRootInActiveWindow();
    } catch (RuntimeException e) {
      return null;
    }
  }

  static List<AccessibilityNodeInfo> tree(AccessibilityNodeInfo root) {
    List<AccessibilityNodeInfo> nodes = new ArrayList<>();
    collect(root, nodes, 0);
    return nodes;
  }

  private static void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> nodes, int depth) {
    if (node == null || depth > 80 || nodes.size() >= MAX_NODES) {
      return;
    }
    nodes.add(node);
    for (int i = 0; i < node.getChildCount(); i++) {
      collect(node.getChild(i), nodes, depth + 1);
    }
  }

  /** Text with * at the start or end for any other text, and | between choices. */
  static List<AccessibilityNodeInfo> byText(AccessibilityNodeInfo root, String pattern) {
    List<AccessibilityNodeInfo> nodes = tree(root);
    List<AccessibilityNodeInfo> found = new ArrayList<>();
    for (String choice : pattern.split("\\|")) {
      for (AccessibilityNodeInfo node : nodes) {
        if (matches(node, choice)) {
          found.add(node);
        }
      }
      if (!found.isEmpty()) {
        break;
      }
    }
    return found;
  }

  static List<AccessibilityNodeInfo> byTextInAllWindows(
      AccessibilityService service, String pattern) {
    List<AccessibilityNodeInfo> found = new ArrayList<>();
    for (AccessibilityWindowInfo window : service.getWindows()) {
      found.addAll(byText(window.getRoot(), pattern));
    }
    return found;
  }

  private static boolean matches(AccessibilityNodeInfo node, String choice) {
    return matches(node.getText(), choice) || matches(node.getContentDescription(), choice);
  }

  static boolean matches(CharSequence value, String choice) {
    if (value == null) {
      return false;
    }
    String text = value.toString().trim().toLowerCase(Locale.ROOT);
    String key = choice.toLowerCase(Locale.ROOT);
    boolean open = key.startsWith("*");
    boolean openEnd = key.length() > 1 && key.endsWith("*");
    key = key.substring(open ? 1 : 0, key.length() - (openEnd ? 1 : 0));
    if (key.isEmpty()) {
      return (open || openEnd) && !text.isEmpty();
    }
    if (open && openEnd) {
      return text.contains(key);
    } else if (open) {
      return text.endsWith(key);
    }
    return openEnd ? text.startsWith(key) : text.equals(key);
  }

  static List<AccessibilityNodeInfo> byId(AccessibilityNodeInfo root, String id) {
    if (root == null) {
      return new ArrayList<>();
    }
    List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(id);
    return found == null ? new ArrayList<>() : found;
  }

  /** The child numbers from the root: 0-1-2. */
  static AccessibilityNodeInfo byPath(AccessibilityNodeInfo root, String path) {
    AccessibilityNodeInfo node = root;
    for (String part : path.split("-")) {
      int index;
      try {
        index = Integer.parseInt(part.trim());
      } catch (NumberFormatException e) {
        return null;
      }
      if (node == null || index < 0 || index >= node.getChildCount()) {
        return null;
      }
      node = node.getChild(index);
    }
    return node;
  }

  /** Taps the item, or the part of the screen around it that can be tapped. */
  static boolean click(AccessibilityNodeInfo node, int action) {
    AccessibilityNodeInfo target = node;
    while (target != null) {
      boolean able =
          action == AccessibilityNodeInfo.ACTION_LONG_CLICK
              ? target.isLongClickable() : target.isClickable();
      if (able) {
        return target.performAction(action);
      }
      target = target.getParent();
    }
    return false;
  }

  /** Checks a state of an item. The names are the ones that Jieshuo commands use. */
  static boolean check(String state, AccessibilityNodeInfo node) {
    if (node == null) {
      return false;
    }
    String type = String.valueOf(node.getClassName());
    switch (state.trim()) {
      case "可编辑":
      case "editable":
        return node.isEditable();
      case "编辑框":
        return node.isEditable() && node.isFocused();
      case "可点击":
      case "clickable":
        return node.isClickable() || node.isCheckable();
      case "可长按":
        return node.isLongClickable();
      case "可选择":
        return node.isCheckable();
      case "已选择":
      case "checked":
        return node.isChecked();
      case "未选择":
        return node.isCheckable() && !node.isChecked();
      case "已选中":
      case "selected":
        return node.isSelected();
      case "未选中":
        return !node.isSelected();
      case "可用":
      case "enabled":
        return node.isEnabled();
      case "不可用":
        return !node.isEnabled();
      case "可见":
      case "visible":
        return node.isVisibleToUser();
      case "可滚动":
        return node.isScrollable();
      case "列表":
        return node.getCollectionInfo() != null
            || type.contains("ListView") || type.contains("RecyclerView");
      case "列表项目":
        return node.getCollectionItemInfo() != null;
      case "网页":
        return type.contains("WebView");
      case "进度条":
        return node.getRangeInfo() != null || type.contains("SeekBar");
      case "图片":
        return type.contains("Image");
      case "按钮":
        return type.contains("Button");
      default:
        return false;
    }
  }
}
