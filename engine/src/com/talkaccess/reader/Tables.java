/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionInfo;
import android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo;
import java.util.HashMap;
import java.util.Map;

/** Rows and columns: says where the user is, and finds the next cell. Used by the engine only. */
final class Tables {

  private static final int MAX_DEPTH = 40;
  private static final int MOST_NODES = 6000;

  private final Context context;

  /** Where the last item was. */
  private AccessibilityNodeInfo table;

  private int row = -1;
  private int column = -1;

  /** The titles of the columns that were looked for already. */
  private final Map<Integer, String> titles = new HashMap<>();

  Tables(Context context) {
    this.context = context;
  }

  // ---------------------------------------------------------------- finding

  static AccessibilityNodeInfo tableOf(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo node = item;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      CollectionInfo info = node.getCollectionInfo();
      if (info != null) {
        return info.getRowCount() > 1 && info.getColumnCount() > 1 ? node : null;
      }
      node = node.getParent();
    }
    return null;
  }

  private static CollectionItemInfo cellOf(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo node = item;
    for (int depth = 0; node != null && depth < MAX_DEPTH; depth++) {
      if (node.getCollectionInfo() != null) {
        return null;
      }
      CollectionItemInfo info = node.getCollectionItemInfo();
      if (info != null) {
        return info;
      }
      node = node.getParent();
    }
    return null;
  }

  private static AccessibilityNodeInfo find(
      AccessibilityNodeInfo node, int row, int column, int[] left, int depth) {
    for (int i = 0; i < node.getChildCount() && depth < MAX_DEPTH && left[0] > 0; i++) {
      AccessibilityNodeInfo child = node.getChild(i);
      if (child == null) {
        continue;
      }
      left[0]--;
      CollectionItemInfo info = child.getCollectionItemInfo();
      if (info != null) {
        if (row >= info.getRowIndex() && row < info.getRowIndex() + Math.max(1, info.getRowSpan())
            && column >= info.getColumnIndex()
            && column < info.getColumnIndex() + Math.max(1, info.getColumnSpan())) {
          return child;
        }
        continue;
      }
      AccessibilityNodeInfo found = find(child, row, column, left, depth + 1);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  /** The cell beside this one, or null at the edge of the table. */
  static AccessibilityNodeInfo beside(
      AccessibilityNodeInfo item, boolean byRows, boolean forward) {
    AccessibilityNodeInfo table = tableOf(item);
    CollectionItemInfo cell = table == null ? null : cellOf(item);
    if (cell == null) {
      return null;
    }
    int row = cell.getRowIndex();
    int column = cell.getColumnIndex();
    if (byRows) {
      row += forward ? Math.max(1, cell.getRowSpan()) : -1;
    } else {
      column += forward ? Math.max(1, cell.getColumnSpan()) : -1;
    }
    CollectionInfo size = table.getCollectionInfo();
    if (row < 0 || column < 0 || row >= size.getRowCount() || column >= size.getColumnCount()) {
      return null;
    }
    return find(table, row, column, new int[] {MOST_NODES}, 0);
  }

  // ---------------------------------------------------------------- speaking

  /** What to say after the text of the item: only what has changed since the last item. */
  String place(AccessibilityNodeInfo item) {
    AccessibilityNodeInfo now = tableOf(item);
    CollectionItemInfo cell = now == null ? null : cellOf(item);
    // Pictures and icons in a grid are no table for the user.
    if (cell == null || !Nodes.isWeb(now) && !isTable(now)) {
      table = null;
      return "";
    }
    StringBuilder text = new StringBuilder();
    boolean isNew = !now.equals(table);
    if (isNew) {
      table = now;
      titles.clear();
    }
    if (isNew || row != cell.getRowIndex()) {
      text.append(", ").append(context.getString(R.string.table_row, cell.getRowIndex() + 1));
    }
    if (isNew || column != cell.getColumnIndex()) {
      text.append(", ")
          .append(context.getString(R.string.table_column, cell.getColumnIndex() + 1));
      String title = cell.getRowIndex() == 0 ? "" : title(now, cell.getColumnIndex());
      if (!title.isEmpty()) {
        text.append(", ").append(title);
      }
    }
    if (isNew) {
      CollectionInfo size = now.getCollectionInfo();
      text.append(", ")
          .append(
              context.getString(R.string.table_size, size.getRowCount(), size.getColumnCount()));
    }
    row = cell.getRowIndex();
    column = cell.getColumnIndex();
    return text.toString();
  }

  private static boolean isTable(AccessibilityNodeInfo node) {
    CharSequence name = node.getClassName();
    return name != null && name.toString().endsWith("TableLayout");
  }

  private String title(AccessibilityNodeInfo table, int column) {
    String known = titles.get(column);
    if (known == null) {
      AccessibilityNodeInfo top = find(table, 0, column, new int[] {200}, 0);
      CollectionItemInfo info = top == null ? null : top.getCollectionItemInfo();
      known = info != null && info.isHeading() ? Nodes.name(top) : "";
      titles.put(column, known);
    }
    return known;
  }
}
