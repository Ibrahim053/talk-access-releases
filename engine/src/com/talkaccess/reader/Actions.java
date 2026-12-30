/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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

  /** Returns the text to speak after it, an empty text for nothing, or null when it failed. */
  interface Task {
    String run();
  }

  static final class Action {
    final String title;
    final int id;
    private final int start;
    private final int end;
    private final boolean copy;

    /** Opens a link or presses a button that belongs to the item, or null. */
    private Task task;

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
        return task.run();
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
      if (!item.performAction(id, place)
          // Android says no when the cursor is there already.
          && !(place != null && item.refresh() && item.getTextSelectionStart() == start
              && item.getTextSelectionEnd() == end)) {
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
  static List<Action> toEdit(Context context, AccessibilityNodeInfo item, Typing typing) {
    List<Action> result = new ArrayList<>();
    result.add(
        new Action(context.getString(R.string.act_press), AccessibilityNodeInfo.ACTION_CLICK));
    addEditing(context, result, item, typing);
    return result;
  }

  /** All that can be done with a text is always here, and works also when nothing is selected. */
  private static void addEditing(
      Context context, List<Action> result, AccessibilityNodeInfo box, Typing typing) {
    ReaderService service = (ReaderService) context;
    Edits edits = typing.edits;
    int length = Edits.text(box).length();
    if (length > 0 && !box.isPassword()) {
      boolean part = Typing.isSelected(box);
      add(result, context.getString(part ? R.string.act_copy : R.string.act_copy_all),
          () -> edit(typing, box, AccessibilityNodeInfo.ACTION_COPY));
      add(result, context.getString(part ? R.string.act_cut : R.string.act_cut_all),
          () -> edit(typing, box, AccessibilityNodeInfo.ACTION_CUT));
    }
    add(result, context.getString(R.string.act_paste),
        () -> edit(typing, box, AccessibilityNodeInfo.ACTION_PASTE));
    if (length > 0) {
      if (!box.isPassword()) {
        add(result, context.getString(R.string.act_select_word), () -> edits.selectWord(box));
      }
      add(result, context.getString(R.string.act_select_all), () -> {
        typing.select(box, true);
        return "";
      });
      result.add(new Action(context.getString(R.string.act_select), SELECT));
      add(result, context.getString(R.string.act_delete), () -> edits.delete(box));
    }
    if (edits.canUndo(box)) {
      add(result, context.getString(R.string.act_undo), () -> edits.undo(box, true));
    }
    if (edits.canRedo(box)) {
      add(result, context.getString(R.string.act_redo), () -> edits.undo(box, false));
    }
    if (length > 0) {
      int select = AccessibilityNodeInfo.ACTION_SET_SELECTION;
      result.add(new Action(context.getString(R.string.act_start), select, 0, 0, false));
      result.add(new Action(context.getString(R.string.act_end), select, length, length, false));
    }
    if (!box.isPassword()) {
      add(result, context.getString(R.string.act_dictate), () -> {
        service.dictate();
        return "";
      });
    }
    add(context, result, box.getActionList(), AccessibilityAction.ACTION_IME_ENTER,
        R.string.act_enter);
  }

  private static String edit(Typing typing, AccessibilityNodeInfo box, int action) {
    typing.edit(box, action);
    return "";
  }

  static List<Action> of(Context context, AccessibilityNodeInfo item, Typing typing) {
    List<Action> result = new ArrayList<>();
    List<AccessibilityAction> given = item.getActionList();
    result.add(
        new Action(context.getString(R.string.act_press), AccessibilityNodeInfo.ACTION_CLICK));
    for (AccessibilityAction action : given) {
      if (isOwn(action)) {
        result.add(new Action(Nodes.clean(action.getLabel()), action.getId()));
      }
    }
    String app = item.isEditable() ? null : ((ReaderService) context).appOf(item);
    if (app != null) {
      ReaderService service = (ReaderService) context;
      add(result, context.getString(R.string.share_link), () -> {
        service.shareApp(app, false);
        return "";
      });
      add(result, context.getString(R.string.share_file), () -> {
        service.shareApp(app, true);
        return "";
      });
      add(result, context.getString(R.string.app_details), () ->
          service.open(new Intent(
              android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.fromParts("package", app, null))) ? "" : null);
    }
    if (item.isEditable()) {
      addEditing(context, result, item, typing);
    } else {
      if (Sounds.of(item) == Sounds.IMAGE) {
        addPicture((ReaderService) context, result);
      }
      for (Links.Link link : Links.all(item)) {
        add(result, link.text, () -> {
          link.open();
          return "";
        });
      }
      for (AccessibilityNodeInfo button : new Loose().of(item)) {
        String name = Nodes.name(button);
        String state = Nodes.state(context, button);
        name = name.isEmpty() ? Names.find(button) : name;
        if (!name.isEmpty()) {
          add(result, state.isEmpty() ? name : name + ", " + state,
              () -> button.performAction(AccessibilityNodeInfo.ACTION_CLICK) ? "" : null);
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

  /** For a picture, like on the iPhone: what it shows, a question about it, and its text. */
  private static void addPicture(ReaderService service, List<Action> result) {
    int[] titles = {
      R.string.act_describe, R.string.act_explore, R.string.act_ask, R.string.act_read_picture
    };
    Gesture[] tasks = {Gesture.DESCRIBE, Gesture.EXPLORE, Gesture.ASK, Gesture.OCR_ITEM};
    for (int i = 0; i < titles.length; i++) {
      Gesture task = tasks[i];
      add(result, service.getString(titles[i]), () -> {
        service.perform(task);
        return "";
      });
    }
  }

  private static void add(
      List<Action> result, String title, Task task) {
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
