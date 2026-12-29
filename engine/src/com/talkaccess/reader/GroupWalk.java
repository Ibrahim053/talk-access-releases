/*
 * Talk Access Fast. Copyright (c) 2026 Talk Access. All rights reserved.
 */
package com.talkaccess.reader;

import android.content.Context;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The grouped navigation of the iPhone: a swipe goes from group to group, two fingers to the right
 * go into a group, and two fingers to the left go out again. Used on the thread of the engine.
 */
final class GroupWalk {

  private static final int MOST = 99;

  private final Context context;
  private final Engine engine;
  private final Speaker speaker;
  private boolean inside;

  GroupWalk(Context context, Engine engine, Speaker speaker) {
    this.context = context;
    this.engine = engine;
    this.speaker = speaker;
  }

  /** Returns false when the usual navigation is wanted. */
  boolean move(boolean forward) {
    if (!Settings.get(context).grouped) {
      inside = false;
      return false;
    }
    AccessibilityNodeInfo item = engine.here();
    if (item == null) {
      return false;
    }
    if (inside) {
      AccessibilityNodeInfo group = Groups.around(item);
      engine.moveTo(node -> engine.isItem(node) && Groups.around(node).equals(group), forward);
      return true;
    }
    AccessibilityNodeInfo next = Groups.next(item, forward, engine::isItem);
    if (next == null && Groups.next(item, !forward, engine::isItem) == null) {
      // The whole screen is one group, so there is nothing to jump over.
      return false;
    }
    engine.goOrStop(next);
    if (next != null) {
      int count = Groups.count(next, engine::isItem, MOST);
      if (count > 1) {
        speaker.say(context.getString(R.string.group_items, count), false);
      }
    }
    return true;
  }

  void enter(boolean in) {
    if (!Settings.get(context).grouped) {
      speaker.play(Sounds.EDGE);
      speaker.say(context.getString(R.string.group_off), true);
      return;
    }
    if (in == inside) {
      speaker.play(Sounds.EDGE);
    } else {
      inside = in;
      speaker.play(Sounds.CLICK);
    }
    speaker.say(context.getString(in ? R.string.group_in : R.string.group_out), true);
  }
}
