/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import java.util.ArrayList;
import java.util.List;

/** The things that can be done with an item, besides pressing it. */
final class Actions {

  /** The ids below this one belong to Android, and the ones that begin with 1 too. */
  private static final int FIRST_OWN_ID = 0x02000000;

  /** Not an action of Android: moving in the text selects it, until it is chosen again. */
  static final int SELECT = -7;

  static final class Action {
    final String title;
    final int id;
    private final int start;
    private final int end;
    private final boolean copy;

    /** Opens a link or presses a button that belongs to the item, or null. */
    private java.util.function.BooleanSupplier task;

    private Action(String title, int id, int start, int end, boolean copy) {
      this.title = title;
      this.id = id;
      this.start = start;
      this.end = end;
      this.copy = copy;
    }

    private Action(String title, int id) {
      this(title, id, -1, -1, false);
    }

    /** Returns the text to speak after it, an empty text for nothing, or null when it failed. */
    String run(Context context, AccessibilityNodeInfo item) {
      if (task != null) {
        return task.getAsBoolean() ? "" : null;
      }
      if (copy) {
        boolean copied = Clips.get(context).copy(Nodes.name(item));
        return context.getString(copied ? R.string.copied : R.string.no_text);
      }
      Bundle place = null;
      if (id == AccessibilityNodeInfo.ACTION_SET_SELECTION) {
        place = new Bundle();
        place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start);
        place.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end);
      }
      if (!item.performAction(id, place)) {
        return null;
      }
      // The app answers by itself to its own actions.
      return id == AccessibilityNodeInfo.ACTION_SET_SELECTION
              || id == AccessibilityNodeInfo.ACTION_COPY
              || id == AccessibilityNodeInfo.ACTION_CUT
          ? title
          : "";
    }
  }

  private Actions() {}

  private static boolean isOwn(AccessibilityAction action) {
    int id = action.getId();
    return (id >= FIRST_OWN_ID || id < 0) && !Nodes.clean(action.getLabel()).isEmpty();
  }

  /** Whether the app offers actions of its own here, like deleting a message in a list. */
  static boolean hasOwn(AccessibilityNodeInfo item) {
    for (AccessibilityAction action : item.getActionList()) {
      if (isOwn(action)) {
        return true;
      }
    }
    return false;
  }

  /** What the rotor offers for editing. The first one is the usual double tap. */
  static List<Action> toEdit(Context context, AccessibilityNodeInfo item) {
    List<Action> result = new ArrayList<>();
    result.add(
        new Action(context.getString(R.string.act_press), AccessibilityNodeInfo.ACTION_CLICK));
    addEditing(context, result, item);
    return result;
  }

  /** The order of the iPhone: copying and pasting come first. */
  private static void addEditing(
      Context context, List<Action> result, AccessibilityNodeInfo item) {
    List<AccessibilityAction> given = item.getActionList();
    add(context, result, given, AccessibilityAction.ACTION_COPY, R.string.act_copy);
    add(context, result, given, AccessibilityAction.ACTION_CUT, R.string.act_cut);
    add(context, result, given, AccessibilityAction.ACTION_PASTE, R.string.act_paste);
    CharSequence text = item.getText();
    boolean hint = android.os.Build.VERSION.SDK_INT >= 26 && item.isShowingHintText();
    int length = text == null || hint ? 0 : text.length();
    if (length > 0) {
      int select = AccessibilityNodeInfo.ACTION_SET_SELECTION;
      result.add(new Action(context.getString(R.string.act_select_all), select, 0, length, false));
      result.add(new Action(context.getString(R.string.act_select), SELECT));
      result.add(new Action(context.getString(R.string.act_start), select, 0, 0, false));
      result.add(new Action(context.getString(R.string.act_end), select, length, length, false));
    }
  }

  static List<Action> of(Context context, AccessibilityNodeInfo item) {
    List<Action> result = new ArrayList<>();
    List<AccessibilityAction> given = item.getActionList();
    result.add(
        new Action(context.getString(R.string.act_press), AccessibilityNodeInfo.ACTION_CLICK));
    for (AccessibilityAction action : given) {
      if (isOwn(action)) {
        result.add(new Action(Nodes.clean(action.getLabel()), action.getId()));
      }
    }
    if (item.isEditable()) {
      addEditing(context, result, item);
    } else {
      for (Links.Link link : Links.all(item)) {
        add(result, link.text, () -> {
          link.open();
          return true;
        });
      }
      for (AccessibilityNodeInfo button : new Loose().of(item)) {
        String name = Nodes.name(button);
        String state = Nodes.state(context, button);
        name = name.isEmpty() ? Names.find(button) : name;
        if (!name.isEmpty()) {
          add(result, state.isEmpty() ? name : name + ", " + state,
              () -> button.performAction(AccessibilityNodeInfo.ACTION_CLICK));
        }
      }
    }
    add(context, result, given, AccessibilityAction.ACTION_EXPAND, R.string.act_expand);
    add(context, result, given, AccessibilityAction.ACTION_COLLAPSE, R.string.act_collapse);
    add(context, result, given, AccessibilityAction.ACTION_DISMISS, R.string.act_dismiss);
    add(context, result, given, AccessibilityAction.ACTION_LONG_CLICK, R.string.act_long);
    if (!item.isPassword() && !item.isEditable() && !Nodes.name(item).isEmpty()) {
      result.add(new Action(context.getString(R.string.act_copy_text), 0, -1, -1, true));
    }
    return result;
  }

  private static void add(
      List<Action> result, String title, java.util.function.BooleanSupplier task) {
    Action action = new Action(title, 0);
    action.task = task;
    result.add(action);
  }

  private static void add(
      Context context, List<Action> result, List<AccessibilityAction> given,
      AccessibilityAction wanted, int title) {
    int place = given.indexOf(wanted);
    if (place >= 0) {
      // Apps can give a better name, for example "Reply" for a long press.
      String label = Nodes.clean(given.get(place).getLabel());
      String text = context.getString(title);
      result.add(new Action(label.isEmpty() ? text : text + ": " + label, wanted.getId()));
    }
  }

  // ---------------------------------------------------------------- sliders

  static boolean isSlider(AccessibilityNodeInfo item) {
    CharSequence name = item.getClassName();
    String type = name == null ? "" : name.toString();
    if (item.getRangeInfo() == null && !type.endsWith("SeekBar") && !type.endsWith("RatingBar")) {
      return false;
    }
    List<AccessibilityAction> given = item.getActionList();
    return given.contains(AccessibilityAction.ACTION_SCROLL_FORWARD)
        || given.contains(AccessibilityAction.ACTION_SCROLL_BACKWARD);
  }

  static boolean slide(AccessibilityNodeInfo item, boolean more) {
    return item.performAction(
        more
            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
  }
}
