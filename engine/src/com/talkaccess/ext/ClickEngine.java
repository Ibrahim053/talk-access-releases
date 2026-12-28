/*
 * Talk Access. Licensed under the Apache License, Version 2.0.
 */
package com.talkaccess.ext;

import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import com.talkaccess.ext.lua.LuaRuntime;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

/**
 * Runs lists of steps: find an item, tap it, wait, go on. Commands and service.click(table) use it.
 *
 * <p>A step is [<][?]selector[<repeat][>attempts][$wait]. The outer table holds choices, an inner
 * table holds steps in order.
 */
final class ClickEngine {

  /** Told once at the end. */
  interface Done {
    void onDone(boolean success, String step, int index);
  }

  private static final int DEFAULT_WAIT = 1000;
  private static final int MAX_WAIT = 600_000;
  private static final int MAX_COUNT = 10_000;

  /** The parts of one step. */
  static final class Step {
    boolean focusOnly;
    boolean optional;
    int attempts = 1;
    int repeats = 1;
    int wait = DEFAULT_WAIT;
    String selector;

    static Step parse(String text) {
      Step step = new Step();
      String rest = text.trim();
      if (rest.startsWith("<")) {
        step.focusOnly = true;
        rest = rest.substring(1);
      }
      if (rest.startsWith("?")) {
        step.optional = true;
        rest = rest.substring(1);
      }
      for (int i = 0; i < 3; i++) {
        int at = Math.max(rest.lastIndexOf('$'), Math.max(rest.lastIndexOf('>'), rest.lastIndexOf('<')));
        if (at <= 0 || at + 1 >= rest.length() || rest.length() - at > 8) {
          break;
        }
        int number;
        try {
          number = Integer.parseInt(rest.substring(at + 1).trim());
        } catch (NumberFormatException e) {
          break;
        }
        char mark = rest.charAt(at);
        if (mark == '$') {
          step.wait = Math.max(0, Math.min(number, MAX_WAIT));
        } else if (mark == '>') {
          step.attempts = Math.max(1, Math.min(number, MAX_COUNT));
        } else {
          step.repeats = Math.max(1, Math.min(number, MAX_COUNT));
        }
        rest = rest.substring(0, at);
      }
      step.selector = rest;
      return step;
    }
  }

  /** What a selector found: an item, or an action that already ran. */
  private static final class Found {
    static final Found DONE = new Found(null, 0);
    final AccessibilityNodeInfo node;
    final int minimumWait;

    Found(AccessibilityNodeInfo node, int minimumWait) {
      this.node = node;
      this.minimumWait = minimumWait;
    }
  }

  private final ReaderHost host;
  private final NamedActions actions;
  private final Touches touches;
  private final Apps apps;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private int generation = 0;

  ClickEngine(ReaderHost host, NamedActions actions, Touches touches, Apps apps) {
    this.host = host;
    this.actions = actions;
    this.touches = touches;
    this.apps = apps;
  }

  /** Stops everything that is still waiting. */
  void cancelAll() {
    generation++;
  }

  boolean run(LuaTable choices, LuaRuntime runtime, Done done) {
    for (int i = 1; i <= choices.length(); i++) {
      LuaValue choice = choices.get(i);
      if (choice.istable()) {
        LuaTable steps = (LuaTable) choice;
        if (steps.length() > 0 && start(steps, runtime, done)) {
          return true;
        }
      } else if (choice.type() == LuaValue.TSTRING) {
        String selector = choice.tojstring();
        Found found = find(selector, runtime);
        if (found != null) {
          activate(found, false);
          done.onDone(true, selector, i);
          return true;
        }
      }
    }
    done.onDone(false, null, -1);
    return false;
  }

  private boolean start(LuaTable steps, LuaRuntime runtime, Done done) {
    LuaValue first = steps.get(1);
    if (first.istable()) {
      int[] index = {Integer.MIN_VALUE};
      int mine = generation;
      boolean started =
          run((LuaTable) first, runtime, (success, step, at) -> {
            index[0] = at;
            if (at > -1) {
              later(mine, 50, () -> next(steps, 2, runtime, done, mine));
            }
          });
      return started || index[0] > -1;
    }
    if (first.type() != LuaValue.TSTRING) {
      return false;
    }
    Step step = Step.parse(first.tojstring());
    Found found = find(step.selector, runtime);
    if (found == null && step.attempts <= 1 && !step.optional) {
      return false;
    }
    after(found, step, 1, steps, runtime, done, generation);
    return true;
  }

  private void next(LuaTable steps, int index, LuaRuntime runtime, Done done, int mine) {
    if (mine != generation || (runtime != null && runtime.isClosed())) {
      return;
    }
    if (index > steps.length()) {
      LuaValue last = steps.get(steps.length());
      done.onDone(true, last.type() == LuaValue.TSTRING ? last.tojstring() : null, index - 1);
      return;
    }
    LuaValue item = steps.get(index);
    if (item.isfunction()) {
      AccessibilityNodeInfo focus = host.focus();
      item = runtime.callback(item, runtime.bridge().toLua(focus), true);
      if (item.isnil() || item.isboolean()) {
        later(mine, 1, () -> next(steps, index + 1, runtime, done, mine));
        return;
      }
    }
    if (item.istable()) {
      run((LuaTable) item, runtime, (success, step, at) ->
          later(mine, 50, () -> next(steps, index + 1, runtime, done, mine)));
      return;
    }
    Step step = Step.parse(item.tojstring());
    after(find(step.selector, runtime), step, index, steps, runtime, done, mine);
  }

  /** Goes on after one try of a step. */
  private void after(
      Found found, Step step, int index, LuaTable steps, LuaRuntime runtime, Done done, int mine) {
    int wait = step.wait;
    if (found != null) {
      activate(found, step.focusOnly);
      wait = Math.max(wait, found.minimumWait);
      step.repeats--;
    } else {
      step.attempts--;
    }
    if (found == null && step.attempts <= 0 && !step.optional) {
      done.onDone(false, step.selector, index);
      return;
    }
    boolean again = found != null ? step.repeats > 0 : step.attempts > 0;
    later(mine, wait, () -> {
      if (again) {
        if (runtime == null || !runtime.isClosed()) {
          after(find(step.selector, runtime), step, index, steps, runtime, done, mine);
        }
      } else {
        next(steps, index + 1, runtime, done, mine);
      }
    });
  }

  private void later(int mine, int wait, Runnable task) {
    handler.postDelayed(
        () -> {
          if (mine == generation) {
            task.run();
          }
        },
        wait);
  }

  private void activate(Found found, boolean focusOnly) {
    if (found.node == null) {
      return;
    }
    found.node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
    if (!focusOnly
        && !NodeFinder.click(found.node, AccessibilityNodeInfo.ACTION_CLICK)) {
      touches.tap(found.node);
    }
  }

  // ---------------------------------------------------------------- selectors

  /** The item that a selector names, for service.findAccessibilityNodeInfo. */
  AccessibilityNodeInfo node(String selector, LuaRuntime runtime) {
    Found found = find(selector, runtime);
    return found == null ? null : found.node;
  }

  private Found find(String selector, LuaRuntime runtime) {
    if (selector.isEmpty()) {
      return null;
    }
    char kind = selector.charAt(0);
    if (kind == '%') {
      return action(selector.substring(1), runtime);
    }
    if (kind == '>') {
      return apps.open(selector.substring(1)) ? Found.DONE : null;
    }
    if (kind == '[' && selector.endsWith("]")) {
      List<AccessibilityNodeInfo> inside =
          items(selector.substring(1, selector.length() - 1), -1, false, null);
      return inside.isEmpty() ? touch(selector) : new Found(inside.get(inside.size() - 1), 0);
    }
    if (kind == '&') {
      String state = selector.substring(1);
      boolean not = state.startsWith("!");
      boolean result = NodeFinder.check(not ? state.substring(1) : state, host.focus());
      return result != not ? Found.DONE : null;
    }

    String text = selector;
    String near = null;
    boolean nearMissing = false;
    int and = text.indexOf('&', 1);
    if (and > 0) {
      String condition = text.substring(and + 1);
      text = text.substring(0, and);
      boolean parent = condition.startsWith("^");
      condition = parent ? condition.substring(1) : condition;
      boolean not = condition.startsWith("!");
      condition = not ? condition.substring(1) : condition;
      if (parent) {
        near = condition;
        nearMissing = not;
      } else if (exists(condition) == not) {
        return null;
      }
    }
    int at = text.lastIndexOf('@');
    boolean everywhere = false;
    if (at > 0) {
      String app = text.substring(at + 1);
      text = text.substring(0, at);
      if (app.equals("*")) {
        everywhere = true;
      } else if (!appFits(app)) {
        return null;
      }
    }
    int number = -1;
    int hash = text.lastIndexOf('#');
    if (hash > 0) {
      try {
        number = Integer.parseInt(text.substring(hash + 1).trim());
        text = text.substring(0, hash);
      } catch (NumberFormatException e) {
        number = -1;
      }
    }
    List<AccessibilityNodeInfo> nodes = items(text, number, everywhere, near == null ? null : near);
    if (near != null) {
      nodes = filterNear(nodes, near, nearMissing);
    }
    int index = number > 0 ? number - 1 : number == 0 ? 0 : nodes.size() + number;
    return index >= 0 && index < nodes.size() ? new Found(nodes.get(index), 0) : null;
  }

  private List<AccessibilityNodeInfo> items(
      String text, int number, boolean everywhere, String near) {
    AccessibilityNodeInfo root = NodeFinder.activeRoot(host.service());
    List<AccessibilityNodeInfo> none = new ArrayList<>();
    if (text.isEmpty()) {
      return none;
    }
    if (text.startsWith("@")) {
      return NodeFinder.byId(root, text.substring(1));
    } else if (text.startsWith("$")) {
      AccessibilityNodeInfo node = NodeFinder.byPath(root, text.substring(1));
      if (node != null) {
        none.add(node);
      }
      return none;
    }
    return everywhere
        ? NodeFinder.byTextInAllWindows(host.service(), text)
        : NodeFinder.byText(root, text);
  }

  private boolean exists(String text) {
    return !items(text, -1, false, null).isEmpty();
  }

  private static List<AccessibilityNodeInfo> filterNear(
      List<AccessibilityNodeInfo> nodes, String near, boolean missing) {
    List<AccessibilityNodeInfo> result = new ArrayList<>();
    for (AccessibilityNodeInfo node : nodes) {
      if (NodeFinder.byText(node.getParent(), near).isEmpty() == missing) {
        result.add(node);
      }
    }
    return result;
  }

  private boolean appFits(String names) {
    boolean not = names.startsWith("!");
    AccessibilityNodeInfo root = NodeFinder.activeRoot(host.service());
    String current = root == null ? "" : apps.label(String.valueOf(root.getPackageName()));
    boolean same = false;
    for (String name : (not ? names.substring(1) : names).split("\\|")) {
      same |= current.equalsIgnoreCase(name.trim())
          || (root != null && name.trim().contentEquals(String.valueOf(root.getPackageName())));
    }
    return same != not;
  }

  // ---------------------------------------------------------------- actions and touches

  private Found action(String text, LuaRuntime runtime) {
    String name = text;
    String argument = "";
    int slash = text.indexOf('/');
    if (slash > 0) {
      name = text.substring(0, slash);
      argument = text.substring(slash + 1);
    }
    boolean speaks = name.equals("朗读") || name.equals("输入") || name.equals("输出")
        || name.equals("انطق") || name.equals("اكتب");
    int and = text.lastIndexOf('&');
    if (and > 0 && !speaks) {
      String condition = text.substring(and + 1);
      boolean not = condition.startsWith("!");
      if (exists(not ? condition.substring(1) : condition) == not) {
        return null;
      }
      return action(text.substring(0, and), runtime);
    }
    if (runtime != null) {
      String function = name;
      int index = -1;
      int hash = name.lastIndexOf('#');
      if (hash > 0) {
        try {
          index = Integer.parseInt(name.substring(hash + 1));
          function = name.substring(0, hash);
        } catch (NumberFormatException e) {
          index = -1;
        }
      }
      LuaValue own = runtime.globals().rawget(function);
      if (own.isfunction()) {
        Varargs args =
            LuaValue.varargsOf(
                runtime.bridge().toLua(host.focus()), LuaValue.valueOf(index));
        return result(runtime.callback(own, args, true), index, runtime);
      }
    }
    Boolean done = actions.run(name, argument, host.focus());
    if (done != null) {
      return done ? Found.DONE : null;
    }
    ExtensionManager manager = ExtensionManager.get();
    return manager != null && manager.runByName(name, host.focus()) ? Found.DONE : null;
  }

  private Found result(LuaValue value, int index, LuaRuntime runtime) {
    if (value.isboolean()) {
      return value.toboolean() ? Found.DONE : null;
    }
    if (value.istable()) {
      LuaValue item = value.get(index);
      if (item.isuserdata()) {
        value = item;
      } else {
        return run((LuaTable) value, runtime, (success, step, at) -> {}) ? Found.DONE : null;
      }
    }
    Object object = value.isuserdata() ? value.touserdata() : null;
    return object instanceof AccessibilityNodeInfo
        ? new Found((AccessibilityNodeInfo) object, 0) : null;
  }

  /** [ms], [x,y], [x,y,ms] or [x1,y1,x2,y2,ms]. */
  private Found touch(String text) {
    double[] values;
    try {
      JSONArray array = new JSONArray(text);
      values = new double[array.length()];
      for (int i = 0; i < values.length; i++) {
        values[i] = array.getDouble(i);
      }
    } catch (JSONException e) {
      return null;
    }
    boolean done;
    int duration = 0;
    switch (values.length) {
      case 1:
        duration = (int) values[0];
        done = touches.press(host.focus(), duration);
        break;
      case 2:
        float[] tap = touches.toPixels(values[0], values[1]);
        done = touches.tap(tap[0], tap[1]);
        break;
      case 3:
        duration = (int) values[2];
        float[] press = touches.toPixels(values[0], values[1]);
        done = touches.press(press[0], press[1], duration);
        break;
      case 5:
        duration = (int) values[4];
        float[] swipe = touches.toPixels(values[0], values[1], values[2], values[3]);
        done = touches.swipe(swipe[0], swipe[1], swipe[2], swipe[3], duration);
        break;
      default:
        return null;
    }
    return done ? new Found(null, duration + 500) : null;
  }

  // ---------------------------------------------------------------- command files

  /** Lines are steps in order. An empty line starts another choice. */
  static LuaTable parseCommand(String text) {
    LuaTable choices = new LuaTable();
    LuaTable steps = new LuaTable();
    for (String raw : (text.replace("\uFEFF", "") + "\n\n").split("\n", -1)) {
      String line = raw.trim();
      if (line.isEmpty() || line.equals("|") || line.equals("||")) {
        if (steps.length() > 0) {
          choices.set(choices.length() + 1, steps);
          steps = new LuaTable();
        }
        continue;
      }
      if (line.matches("[{}]+")) {
        continue;
      }
      if (line.indexOf('>') < 0 && line.indexOf('<') < 0 && line.indexOf('$') < 0
          && line.indexOf('%') < 0) {
        line += ">15";
      }
      steps.set(steps.length() + 1, LuaValue.valueOf(line));
    }
    return choices;
  }
}
