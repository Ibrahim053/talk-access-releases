/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

/** The groups of the screen, such as lists and bars, and what lies above and below an item. */
final class Groups {

  private Groups() {}

  /** The list, the bar or the page around an item. */
  static AccessibilityNodeInfo around(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo node = item;
    AccessibilityNodeInfo top = item;
    for (int depth = 0; node != null && depth < 60; depth++) {
      if (!node.equals(item) && (node.isScrollable() || node.getCollectionInfo() != null)) {
        return node;
      }
      top = node;
      node = node.getParent();
    }
    return top;
  }

  /** The first item of the next or the previous group on the screen, or null. */
  static AccessibilityNodeInfo next(
      AccessibilityNodeInfo item, boolean forward, Nodes.Filter filter) {
    AccessibilityNodeInfo now = around(item);
    AccessibilityNodeInfo found = item;
    AccessibilityNodeInfo next = null;
    for (int i = 0; i < 300 && next == null; i++) {
      found = Order.next(found, forward, filter);
      if (found == null) {
        break;
      }
      if (!around(found).equals(now)) {
        next = found;
      }
    }
    if (next != null && !forward) {
      // Backward comes to the end of the group, but the user wants its beginning.
      AccessibilityNodeInfo group = around(next);
      for (int i = 0; i < 300; i++) {
        AccessibilityNodeInfo before = Order.next(next, false, filter);
        if (before == null || !around(before).equals(group)) {
          break;
        }
        next = before;
      }
    }
    return next;
  }

  /** How many items the group has from its first one on. */
  static int count(AccessibilityNodeInfo first, Nodes.Filter filter, int most) {
    AccessibilityNodeInfo group = around(first);
    int count = 0;
    AccessibilityNodeInfo item = first;
    while (item != null && count < most && around(item).equals(group)) {
      count++;
      item = Order.next(item, true, filter);
    }
    return count;
  }

  /** The nearest item that lies straight above or below, or null. */
  static AccessibilityNodeInfo straight(
      AccessibilityNodeInfo root, AccessibilityNodeInfo item, boolean forward) {
    Rect from = new Rect();
    Rect place = new Rect();
    item.getBoundsInScreen(from);
    AccessibilityNodeInfo best = null;
    int nearest = Integer.MAX_VALUE;
    AccessibilityNodeInfo other = Order.edge(root, true, Nodes::isStop);
    for (int i = 0; other != null && i < 300; i++) {
      other.getBoundsInScreen(place);
      int away = forward ? place.top - from.bottom : from.top - place.bottom;
      // Neighbours can overlap by a few pixels.
      if (away > -from.height() / 3 && away < nearest && !other.equals(item)
          && place.left < from.right && place.right > from.left) {
        nearest = away;
        best = other;
      }
      other = Order.next(other, true, Nodes::isStop);
    }
    return best;
  }
}
