/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;

/** Which item comes before and after another one. Used on the thread of the engine only. */
final class Order {

  private static final int MAX_STEPS = 6000;
  private static final int MAX_DEPTH = 60;

  /** The last list of children, because a walk asks for the same one many times. */
  private static AccessibilityNodeInfo parentOfChildren;

  private static List<AccessibilityNodeInfo> children;

  private Order() {}

  /** The next item that the filter accepts, without the item itself. */
  static AccessibilityNodeInfo next(AccessibilityNodeInfo from, boolean forward, Nodes.Filter filter) {
    parentOfChildren = null;
    AccessibilityNodeInfo node = from;
    for (int steps = 0; steps < MAX_STEPS; steps++) {
      node = forward ? after(node) : before(node);
      if (node == null) {
        return null;
      }
      if (filter.accepts(node)) {
        return node;
      }
    }
    return null;
  }

  /**
   * The same, but from the top of the screen down to the item. Old phones sometimes do not know the
   * way from a row back to its list, and then the short way ends too early.
   */
  static AccessibilityNodeInfo nextFromTop(
      AccessibilityNodeInfo root, AccessibilityNodeInfo from, boolean forward,
      Nodes.Filter filter) {
    parentOfChildren = null;
    AccessibilityNodeInfo before = null;
    boolean passed = false;
    List<AccessibilityNodeInfo> open = new ArrayList<>();
    open.add(root);
    for (int steps = 0; !open.isEmpty() && steps < MAX_STEPS; steps++) {
      AccessibilityNodeInfo node = open.remove(open.size() - 1);
      if (node.equals(from)) {
        if (!forward) {
          return before;
        }
        passed = true;
      } else if ((passed || !forward) && filter.accepts(node)) {
        if (passed) {
          return node;
        }
        before = node;
      }
      if (canEnter(node)) {
        List<AccessibilityNodeInfo> inside = children(node);
        for (int i = inside.size() - 1; i >= 0; i--) {
          open.add(inside.get(i));
        }
      }
    }
    return null;
  }

  /** The first or the last item inside. */
  static AccessibilityNodeInfo edge(AccessibilityNodeInfo root, boolean first, Nodes.Filter filter) {
    if (first) {
      if (filter.accepts(root)) {
        return root;
      }
      AccessibilityNodeInfo found = next(root, true, filter);
      return found != null && isInside(found, root) ? found : null;
    }
    parentOfChildren = null;
    AccessibilityNodeInfo last = deepest(root);
    if (filter.accepts(last)) {
      return last;
    }
    AccessibilityNodeInfo found = last.equals(root) ? null : next(last, false, filter);
    return found != null && (found.equals(root) || isInside(found, root)) ? found : null;
  }

  /** The item that is closest to a place, as long as nothing more important comes. */
  static AccessibilityNodeInfo nearest(
      AccessibilityNodeInfo root, android.graphics.Rect to,
      java.util.function.BooleanSupplier goesOn) {
    AccessibilityNodeInfo best = null;
    long distance = Long.MAX_VALUE;
    android.graphics.Rect place = new android.graphics.Rect();
    AccessibilityNodeInfo item = edge(root, true, Nodes::isStop);
    for (int i = 0; item != null && i < 200 && goesOn.getAsBoolean(); i++) {
      item.getBoundsInScreen(place);
      // The height counts more, because lists go from the top to the bottom.
      long away = 4L * Math.abs(place.centerY() - to.centerY())
          + Math.abs(place.centerX() - to.centerX());
      if (away < distance) {
        distance = away;
        best = item;
      }
      item = next(item, true, Nodes::isStop);
    }
    return best;
  }

  static boolean isInside(AccessibilityNodeInfo node, AccessibilityNodeInfo outer) {
    AccessibilityNodeInfo parent = node.getParent();
    for (int depth = 0; parent != null && depth < MAX_DEPTH; depth++) {
      if (parent.equals(outer)) {
        return true;
      }
      parent = parent.getParent();
    }
    return false;
  }

  /** Items in a part that cannot be seen are left out with the whole part, except in web pages. */
  private static boolean canEnter(AccessibilityNodeInfo node) {
    return node.getChildCount() > 0 && (Nodes.isVisible(node) || Nodes.isWeb(node));
  }

  private static AccessibilityNodeInfo after(AccessibilityNodeInfo node) {
    if (canEnter(node)) {
      AccessibilityNodeInfo child = child(node, 0, 1);
      if (child != null) {
        return child;
      }
    }
    AccessibilityNodeInfo below = node;
    for (int depth = 0; depth < MAX_DEPTH; depth++) {
      AccessibilityNodeInfo parent = below.getParent();
      if (parent == null) {
        return null;
      }
      int index = indexOf(parent, below);
      if (index < 0) {
        return null;
      }
      AccessibilityNodeInfo sibling = child(parent, index + 1, 1);
      if (sibling != null) {
        return sibling;
      }
      below = parent;
    }
    return null;
  }

  private static AccessibilityNodeInfo before(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo parent = node.getParent();
    if (parent == null) {
      return null;
    }
    int index = indexOf(parent, node);
    AccessibilityNodeInfo sibling = index <= 0 ? null : child(parent, index - 1, -1);
    return sibling == null ? parent : deepest(sibling);
  }

  private static AccessibilityNodeInfo deepest(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo deep = node;
    for (int depth = 0; depth < MAX_DEPTH && canEnter(deep); depth++) {
      AccessibilityNodeInfo child = child(deep, deep.getChildCount() - 1, -1);
      if (child == null) {
        break;
      }
      deep = child;
    }
    return deep;
  }

  private static AccessibilityNodeInfo child(AccessibilityNodeInfo parent, int start, int step) {
    List<AccessibilityNodeInfo> all = children(parent);
    int place = step > 0 ? start : Math.min(start, all.size() - 1);
    return place >= 0 && place < all.size() ? all.get(place) : null;
  }

  private static int indexOf(AccessibilityNodeInfo parent, AccessibilityNodeInfo node) {
    return children(parent).indexOf(node);
  }

  /** The children in the order in which the app wants them to be read. */
  private static List<AccessibilityNodeInfo> children(AccessibilityNodeInfo parent) {
    if (parent.equals(parentOfChildren)) {
      return children;
    }
    int count = parent.getChildCount();
    List<AccessibilityNodeInfo> all = new ArrayList<>(count);
    for (int i = 0; i < count; i++) {
      AccessibilityNodeInfo child = parent.getChild(i);
      if (child != null) {
        // Android 5.0 may remember it as it was before the window appeared.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.LOLLIPOP && !Nodes.isVisible(child)) {
          child.refresh();
        }
        all.add(child);
      }
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && all.size() > 1) {
      sort(all);
    }
    parentOfChildren = parent;
    children = all;
    return all;
  }

  private static void sort(List<AccessibilityNodeInfo> all) {
    for (AccessibilityNodeInfo node : new ArrayList<>(all)) {
      AccessibilityNodeInfo other = node.getTraversalBefore();
      boolean before = other != null;
      if (!before) {
        other = node.getTraversalAfter();
      }
      int target = other == null ? -1 : holder(all, other);
      int place = all.indexOf(node);
      if (target < 0 || target == place || (before ? place < target : place > target)) {
        continue;
      }
      all.remove(place);
      // The other one has moved when this one was before it.
      int moved = place < target ? target - 1 : target;
      all.add(before ? moved : moved + 1, node);
    }
  }

  /** The child that is the node or has it inside. */
  private static int holder(List<AccessibilityNodeInfo> all, AccessibilityNodeInfo node) {
    AccessibilityNodeInfo part = node;
    for (int depth = 0; part != null && depth < MAX_DEPTH; depth++) {
      int place = all.indexOf(part);
      if (place >= 0) {
        return place;
      }
      part = part.getParent();
    }
    return -1;
  }
}
