/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The small buttons that belong to something else, like the ones under a comment or a post. The
 * rotor can leave them out, or offer them as actions of the item. Used on the thread of the engine.
 */
final class Loose {

  private static final int MOST = 15;
  private static final int MAX_DEPTH = 60;

  /** What was found out about a row while one swipe looks for its item. */
  private final Map<AccessibilityNodeInfo, Boolean> rows = new HashMap<>();

  /** What the user came for: a post, a comment or a message, but none of its buttons. */
  boolean isMain(AccessibilityNodeInfo node) {
    return !isSide(node);
  }

  /** Whether the item is only a button of something else in a list. */
  boolean isSide(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo row = row(node);
    if (row == null) {
      return false;
    }
    if (Posts.isFeed(node, row)) {
      return !Posts.isMain(node, row);
    }
    if (row.equals(node)) {
      return isInFlatList(node);
    }
    if (isPartOfPost(node, row)) {
      return true;
    }
    if (!isSmall(node, row)) {
      return false;
    }
    Boolean known = rows.get(row);
    if (known == null) {
      known = hasMain(row) || count(row) > 1 && followsMain(row);
      rows.put(row, known);
    }
    return known;
  }

  /**
   * The post tells all of it in one text, or the thing is only the picture that belongs to the text
   * before it.
   */
  private static boolean isPartOfPost(AccessibilityNodeInfo node, AccessibilityNodeInfo row) {
    if (node.isEditable() || Nodes.isHeading(node)) {
      return false;
    }
    AccessibilityNodeInfo around = node.getParent();
    for (int depth = 0; around != null && depth < 20; depth++) {
      if (Nodes.isActionable(around) && !Nodes.ownText(around).isEmpty()) {
        return true;
      }
      if (around.equals(row)) {
        break;
      }
      around = around.getParent();
    }
    if (!Posts.isPicture(node)) {
      return false;
    }
    AccessibilityNodeInfo before =
        Order.edge(row, true, other -> other.equals(node)
            || Nodes.isStop(other) && !isSmall(other, row) && !Posts.isPicture(other));
    return before != null && !before.equals(node);
  }

  /** The buttons of the item: the ones that come after it, and in its own row also before it. */
  List<AccessibilityNodeInfo> of(AccessibilityNodeInfo item) {
    List<AccessibilityNodeInfo> found = new ArrayList<>();
    if (row(item) == null || isSide(item)) {
      return found;
    }
    AccessibilityNodeInfo row = row(item);
    if (Posts.isFeed(item, row)) {
      return Posts.parts(item, this);
    }
    AccessibilityNodeInfo node = item;
    for (int i = 0; i < MOST; i++) {
      node = Order.next(node, false, Nodes::isStop);
      if (node == null || !isSide(node) || !row.equals(row(node))) {
        break;
      }
      found.add(0, node);
    }
    if (node != null && row.equals(row(node))) {
      // They stand between two items of the row and belong to the one before.
      found.clear();
    }
    node = item;
    for (int i = 0; i < MOST; i++) {
      node = Order.next(node, true, Nodes::isStop);
      if (node == null || !isSide(node)) {
        break;
      }
      found.add(node);
    }
    return found;
  }

  /** The part of a list that holds the item, or null outside of lists. */
  private static AccessibilityNodeInfo row(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo node = item;
    // Many lists have one box in them, and only that one holds the rows.
    AccessibilityNodeInfo part = item;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      AccessibilityNodeInfo parent = node.getParent();
      if (parent != null && parent.getChildCount() > 1) {
        part = node;
      }
      if (parent != null && Nodes.isList(parent)) {
        return part;
      }
      node = parent;
    }
    return null;
  }

  private static boolean isSmall(AccessibilityNodeInfo node, AccessibilityNodeInfo row) {
    if (node.isEditable() || Nodes.isHeading(node)) {
      return false;
    }
    int kind = Sounds.of(node);
    String type = String.valueOf(node.getClassName());
    boolean button = kind == Sounds.BUTTON || kind == Sounds.TOGGLE || kind == Sounds.CHECKBOX
        || type.endsWith("ImageView");
    if (!node.isClickable() && !node.isCheckable() && !(button && Nodes.isActionable(node))) {
      return false;
    }
    Rect place = new Rect();
    Rect around = new Rect();
    node.getBoundsInScreen(place);
    row.getBoundsInScreen(around);
    if (place.width() * 20 >= around.width() * 9) {
      return false;
    }
    return button || Nodes.name(node).length() <= 40;
  }

  private static boolean hasMain(AccessibilityNodeInfo row) {
    if (Nodes.isStop(row)) {
      return true;
    }
    return hasMain(row, row, 0);
  }

  private static boolean hasMain(
      AccessibilityNodeInfo node, AccessibilityNodeInfo row, int depth) {
    for (int i = 0; i < node.getChildCount() && depth < 20; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child == null || !Nodes.isVisible(child)) {
        continue;
      }
      if (Nodes.isStop(child) ? !isSmall(child, row) : hasMain(child, row, depth + 1)) {
        return true;
      }
    }
    return false;
  }

  private static int count(AccessibilityNodeInfo node) {
    int count = 0;
    for (int i = 0; i < node.getChildCount(); i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child != null && Nodes.isVisible(child)) {
        count += Nodes.isStop(child) ? 1 : count(child);
      }
    }
    return count;
  }

  /**
   * Android leaves out boxes that only arrange things, so everything can lie side by side in the
   * list. Then two small buttons on one line belong to the text before them.
   */
  private static boolean isInFlatList(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo list = node.getParent();
    if (list == null || !isSmall(node, list)) {
      return false;
    }
    boolean main = false;
    AccessibilityNodeInfo before = null;
    for (int i = 0; i < list.getChildCount(); i++) {
      AccessibilityNodeInfo child = list.getChild(i);
      if (child == null || !Nodes.isStop(child)) {
        continue;
      }
      if (child.equals(node)) {
        if (!main || isBeside(before, node, list)) {
          return main;
        }
        before = child;
      } else if (node.equals(before)) {
        return isBeside(child, node, list);
      } else {
        main |= !isSmall(child, list);
        before = child;
      }
    }
    return false;
  }

  private static boolean isBeside(
      AccessibilityNodeInfo other, AccessibilityNodeInfo node, AccessibilityNodeInfo list) {
    if (other == null || !isSmall(other, list)) {
      return false;
    }
    Rect one = new Rect();
    Rect two = new Rect();
    other.getBoundsInScreen(one);
    node.getBoundsInScreen(two);
    return one.centerY() > two.top && one.centerY() < two.bottom;
  }

  /** Some apps put the buttons of a post into a row of their own under it. */
  private static boolean followsMain(AccessibilityNodeInfo row) {
    AccessibilityNodeInfo list = row.getParent();
    AccessibilityNodeInfo before = null;
    for (int i = 0; list != null && i < list.getChildCount(); i++) {
      AccessibilityNodeInfo child = list.getChild(i);
      if (row.equals(child)) {
        return before != null;
      }
      if (child != null && Nodes.isVisible(child) && hasMain(child)) {
        before = child;
      }
    }
    return false;
  }
}
