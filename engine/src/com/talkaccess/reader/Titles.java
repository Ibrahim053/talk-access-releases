/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The headings of a screen. Web pages mark them, but most apps only write them larger, or put them
 * alone above a part of a list. Used on the thread of the engine.
 */
final class Titles {

  private static final int LONGEST = 60;
  private static final float LARGE_SP = 19.5f;

  private Titles() {}

  static boolean isTitle(AccessibilityNodeInfo node) {
    if (Nodes.isHeading(node)) {
      return true;
    }
    if (Nodes.isWeb(node) || Nodes.isActionable(node)) {
      return false;
    }
    String text = Nodes.ownText(node);
    if (text.isEmpty() || text.length() > LONGEST || text.endsWith(".")
        || text.codePoints().noneMatch(Character::isLetter)) {
      return false;
    }
    return isLarge(node) || isAboveRows(node);
  }

  private static boolean isLarge(AccessibilityNodeInfo node) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        || !node.getAvailableExtraData()
            .contains(AccessibilityNodeInfo.EXTRA_DATA_RENDERING_INFO_KEY)
        || !node.refreshWithExtraData(
            AccessibilityNodeInfo.EXTRA_DATA_RENDERING_INFO_KEY, new Bundle())) {
      return false;
    }
    AccessibilityNodeInfo.ExtraRenderingInfo info = node.getExtraRenderingInfo();
    return info != null
        && info.getTextSizeInPx() >= LARGE_SP
            * Resources.getSystem().getDisplayMetrics().scaledDensity;
  }

  /** A short text alone on its line in a list, with a row to press under it. */
  private static boolean isAboveRows(AccessibilityNodeInfo node) {
    AccessibilityNodeInfo list = node.getParent();
    for (int depth = 0; list != null && !Nodes.isList(list); depth++) {
      list = depth < 4 ? list.getParent() : null;
    }
    if (list == null) {
      return false;
    }
    AccessibilityNodeInfo next = Order.next(node, true, Nodes::isStop);
    AccessibilityNodeInfo before = Order.next(node, false, Nodes::isStop);
    return isRow(next, list, node) && (before == null || !Order.isInside(before, list)
        || isRow(before, list, node));
  }

  private static boolean isRow(
      AccessibilityNodeInfo item, AccessibilityNodeInfo list, AccessibilityNodeInfo title) {
    if (item == null || !Nodes.isActionable(item) || !Order.isInside(item, list)) {
      return false;
    }
    Rect row = new Rect();
    Rect around = new Rect();
    Rect own = new Rect();
    item.getBoundsInScreen(row);
    list.getBoundsInScreen(around);
    title.getBoundsInScreen(own);
    return row.width() * 10 >= around.width() * 7
        && (row.top >= own.bottom || row.bottom <= own.top);
  }
}
